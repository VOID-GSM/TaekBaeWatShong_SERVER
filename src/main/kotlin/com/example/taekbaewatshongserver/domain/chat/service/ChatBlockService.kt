package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatBlockRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockCreateResult
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockListResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockState
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.repository.ChatBlockRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

/**
 * 채팅 상대 차단.
 *
 * 택배·분실 신고 연락이 끊기지 않도록 관리자(ADMIN)가 낀 조합은 차단할 수 없다.
 * 학생↔선생님 채팅 상대, 학생↔학생회 학생(학생회 상담방 상대 포함)끼리만 차단한다. 규칙은 [ChatPolicy.isBlockable]에 있다.
 * 차단은 양방향으로 막는다. 누가 차단했든 두 사람은 서로 메시지를 보내거나 새 채팅방을 만들 수 없고, 학생회 연계에서도 서로 고르지 않는다.
 */
@Service
@Transactional(readOnly = true)
class ChatBlockService(
    private val chatBlockRepository: ChatBlockRepository,
    private val chatRoomRepository: ChatRoomRepository,
    private val userRepository: UserRepository,
    private val chatBlockCreator: ChatBlockCreator,
) {

    // 동시 차단 경합에서 진 경우, 상대 트랜잭션이 커밋한 차단을 재조회로 볼 수 있어야 하므로 READ_COMMITTED를 쓴다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun block(user: User, request: ChatBlockRequest): ChatBlockCreateResult {
        if (user.id == request.userId) {
            throw ChatException.SelfBlock()
        }
        val target = userRepository.findById(request.userId)
            .orElseThrow { ChatException.PartnerNotFound("차단할 사용자를 찾을 수 없습니다.") }
        if (target.isWithdrawn) {
            throw ChatException.PartnerWithdrawn()
        }
        if (!isBlockable(user, target)) {
            throw ChatException.NotBlockable()
        }

        chatBlockRepository.findByBlockerAndBlocked(user, target)?.let {
            return ChatBlockCreateResult(ChatBlockResponse.from(it), created = false)
        }

        val saved = try {
            chatBlockCreator.create(user, target)
        } catch (e: DataIntegrityViolationException) {
            val existing = chatBlockRepository.findByBlockerAndBlocked(user, target) ?: throw e
            return ChatBlockCreateResult(ChatBlockResponse.from(existing), created = false)
        }
        return ChatBlockCreateResult(ChatBlockResponse.from(saved), created = true)
    }

    /** 차단하지 않은 상대여도 결과는 같으므로 그대로 성공한다. */
    @Transactional
    fun unblock(user: User, userId: Long) {
        chatBlockRepository.deleteByPair(user, userRepository.getReferenceById(userId))
    }

    fun getMyBlocks(user: User): ChatBlockListResponse = ChatBlockListResponse(
        blocks = chatBlockRepository.findAllByBlockerOrderByCreatedAtDescIdDesc(user).map { ChatBlockResponse.from(it) },
    )

    fun isBlockedBetween(user: User, partner: User): Boolean = chatBlockRepository.existsBetween(requireNotNull(user.id), requireNotNull(partner.id))

    fun stateBetween(user: User, partner: User): ChatBlockState = statesOf(user)[partner.id] ?: ChatBlockState.NONE

    /** 채팅방 목록처럼 상대가 여럿일 때 한 번의 조회로 상대 id별 차단 상태를 만든다. */
    fun statesOf(user: User): Map<Long, ChatBlockState> {
        val userId = requireNotNull(user.id)
        val pairs = chatBlockRepository.findPairsInvolving(userId)
        val blockedByMe = pairs.filter { it.blockerId == userId }.map { it.blockedId }.toSet()
        val blockedMe = pairs.filter { it.blockedId == userId }.map { it.blockerId }.toSet()
        return (blockedByMe + blockedMe).associateWith {
            ChatBlockState(blockedByMe = it in blockedByMe, blockedByPartner = it in blockedMe)
        }
    }

    private fun isBlockable(user: User, target: User): Boolean {
        val (low, high) = ChatRoom.orderPair(user, target)
        return ChatPolicy.isBlockable(user, target, chatRoomRepository.findByParticipantLowAndParticipantHigh(low, high))
    }
}
