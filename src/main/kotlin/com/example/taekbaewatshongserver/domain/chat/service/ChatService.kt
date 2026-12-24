package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.*
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

private const val DEFAULT_SIZE = 30
private const val MAX_SIZE = 100

@Service
@Transactional(readOnly = true)
class ChatService(
    private val chatRoomRepository: ChatRoomRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val userRepository: UserRepository,
    private val chatRoomCreator: ChatRoomCreator,
    private val chatUnreadCounter: ChatUnreadCounter,
    private val chatSocketPublisher: ChatSocketPublisher,
    private val chatBlockService: ChatBlockService,
    private val chatContentFilter: ChatContentFilter,
    private val adminBootstrap: AdminBootstrap,
    private val eventPublisher: ApplicationEventPublisher,
) {

    fun getPartners(user: User, keyword: String?, page: Int?, size: Int?): ChatPartnerListResponse {
        val condition = ChatPolicy.partnerCondition(user)
        if (condition.isEmpty) {
            return ChatPartnerListResponse(partners = emptyList(), hasNext = false)
        }
        val pageable = PageRequest.of((page ?: 0).coerceAtLeast(0), (size ?: DEFAULT_SIZE).coerceIn(1, MAX_SIZE))

        val partners = userRepository.findChatPartners(
            userId = requireNotNull(user.id),
            roles = condition.roles,
            dataGsmOnlyRole = condition.dataGsmOnlyRole,
            pattern = "%${keyword?.trim().orEmpty()}%",
            pageable = pageable,
        )

        return ChatPartnerListResponse(
            partners = partners.content.map { ChatPartnerResponse.from(it, voidTeam = adminBootstrap.isVoidTeam(it)) },
            hasNext = partners.hasNext(),
        )
    }

    // 동시 생성 경합에서 진 경우, 상대 트랜잭션이 커밋한 방을 재조회로 볼 수 있어야 하므로 READ_COMMITTED를 쓴다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun createOrGetRoom(user: User, request: ChatRoomCreateRequest): ChatRoomCreateResult {
        val partner = userRepository.findById(request.partnerId)
            .orElseThrow { ChatException.PartnerNotFound() }

        val type = ChatPolicy.resolveRoomType(user, partner)
        return findOrCreateRoom(type, user, partner)
    }

    /**
     * 챗봇 연계용 방을 만들거나 기존 방을 돌려준다. 학생부(STAFF)·학생회(COUNCIL) 방만 받는다.
     * 호출자(ChatbotHandoffService) 트랜잭션에 합류하므로 [createOrGetRoom]과 같은 격리 수준을 쓴다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun createOrGetHandoffRoom(student: User, assignee: User, type: ChatRoomType): ChatRoomCreateResult {
        when (type) {
            ChatRoomType.COUNCIL -> ChatPolicy.resolveCouncilRoomType(student, assignee)
            ChatRoomType.STAFF -> if (ChatPolicy.resolveRoomType(student, assignee) != ChatRoomType.STAFF) {
                throw ChatException.NotAllowed()
            }
            ChatRoomType.CLIENT -> throw ChatException.NotAllowed()
        }
        return findOrCreateRoom(type, student, assignee)
    }

    fun getMyRooms(user: User): ChatRoomListResponse {
        val rooms = chatRoomRepository.findAllByParticipant(user)
            .filter { ChatPolicy.canAccessRoom(user, it) }

        if (rooms.isEmpty()) {
            return ChatRoomListResponse(totalUnreadCount = 0, rooms = emptyList())
        }

        val unreadCounts = chatUnreadCounter.byRooms(rooms.map { it.id }, user)
        val blockStates = chatBlockService.statesOf(user)

        return ChatRoomListResponse(
            totalUnreadCount = unreadCounts.values.sum(),
            rooms = rooms.map {
                ChatRoomResponse.of(
                    room = it,
                    viewer = user,
                    unreadCount = unreadCounts[it.id] ?: 0,
                    blockState = blockStates[it.partnerOf(user).id] ?: ChatBlockState.NONE,
                    partnerIsVoidTeam = adminBootstrap.isVoidTeam(it.partnerOf(user)),
                )
            },
        )
    }

    fun getRoom(user: User, roomId: Long): ChatRoomResponse {
        val room = findParticipatingRoom(user, roomId)
        return roomResponseOf(room, user)
    }

    fun getMessages(user: User, roomId: Long, cursor: Long?, size: Int?): ChatMessageListResponse {
        val room = findParticipatingRoom(user, roomId)

        val pageSize = (size ?: DEFAULT_SIZE).coerceIn(1, MAX_SIZE)
        val pageable = PageRequest.of(0, pageSize + 1)

        val messages = if (cursor != null) {
            chatMessageRepository.findByRoomAndIdLessThanOrderByIdDesc(room, cursor, pageable)
        } else {
            chatMessageRepository.findByRoomOrderByIdDesc(room, pageable)
        }

        val hasNext = messages.size > pageSize
        val content = if (hasNext) messages.subList(0, pageSize) else messages
        val nextCursor = if (hasNext) content.last().id else null

        return ChatMessageListResponse(
            messages = content.map { ChatMessageResponse.of(it, user) },
            nextCursor = nextCursor,
        )
    }

    @Transactional
    fun sendMessage(user: User, roomId: Long, request: ChatMessageSendRequest): ChatMessageResponse {
        val room = findParticipatingRoom(user, roomId)

        val partner = room.partnerOf(user)
        ChatPolicy.requireCanSend(user, room)
        if (chatBlockService.isBlockedBetween(user, partner)) {
            throw ChatException.Blocked()
        }
        val content = request.content.trim()
        // 채팅방에 글이 들어가는 경로는 이 메서드 하나다(챗봇 연계 요약 포함). 가려서 보내지 않고 거부해, 보낸 사람이 직접 고치게 한다.
        if (chatContentFilter.containsBannedWord(content)) {
            throw ChatException.InappropriateContent()
        }

        val message = chatMessageRepository.save(
            ChatMessage(
                room = room,
                sender = user,
                content = content,
            ),
        )
        chatRoomRepository.updateLastMessageIfNewer(room.id, ChatRoom.previewOf(message.content), message.createdAt)
        chatSocketPublisher.publishMessageSent(room, message)
        eventPublisher.publishEvent(ChatMessagePushEvent(recipientId = requireNotNull(partner.id), roomId = room.id, messageId = message.id))

        return ChatMessageResponse.of(message, user)
    }

    @Transactional
    fun markAsRead(user: User, roomId: Long): ChatMessageReadResponse {
        val room = findParticipatingRoom(user, roomId)
        val readCount = chatMessageRepository.markAllAsReadBy(room, user)
        if (readCount > 0) {
            chatSocketPublisher.publishMessagesRead(room, user)
        }

        return ChatMessageReadResponse(roomId = roomId, readCount = readCount, unreadCount = 0)
    }

    private fun findParticipatingRoom(user: User, roomId: Long): ChatRoom {
        val room = chatRoomRepository.findWithParticipantsById(roomId)
            ?: throw ChatException.RoomNotFound()

        if (!room.contains(user)) {
            throw ChatException.NotParticipant()
        }
        if (!ChatPolicy.canAccessRoom(user, room)) {
            throw ChatException.NotAllowed()
        }

        return room
    }

    private fun findOrCreateRoom(type: ChatRoomType, user: User, partner: User): ChatRoomCreateResult {
        val (low, high) = ChatRoom.orderPair(user, partner)

        chatRoomRepository.findByParticipantLowAndParticipantHigh(low, high)?.let {
            return ChatRoomCreateResult(roomResponseOf(it, user), created = false)
        }
        if (chatBlockService.isBlockedBetween(user, partner)) {
            throw ChatException.Blocked()
        }

        val savedRoom = try {
            chatRoomCreator.create(type, user, partner)
        } catch (e: DataIntegrityViolationException) {
            val existingRoom = chatRoomRepository.findByParticipantLowAndParticipantHigh(low, high)
                ?: throw e
            return ChatRoomCreateResult(roomResponseOf(existingRoom, user), created = false)
        }

        return ChatRoomCreateResult(roomResponseOf(savedRoom, user), created = true)
    }

    private fun roomResponseOf(room: ChatRoom, user: User): ChatRoomResponse = ChatRoomResponse.of(
        room = room,
        viewer = user,
        unreadCount = chatUnreadCounter.ofRoom(room, user),
        blockState = chatBlockService.stateBetween(user, room.partnerOf(user)),
        partnerIsVoidTeam = adminBootstrap.isVoidTeam(room.partnerOf(user)),
    )
}
