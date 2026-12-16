package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.controller.ChatReportController
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatBlockRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageReportRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatReportProcessRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportReason
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotAssigneeSelector
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.exception.ChatException
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 차단·신고를 커밋까지 실행해 유니크 제약, 외래 키 삭제 순서, 숨김 표시를 확인한다.
 * 테스트 트랜잭션으로 감싸지 않아 서비스 트랜잭션이 실제로 커밋되며, 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest
class ChatReportBlockIntegrationTest @Autowired constructor(
    private val chatService: ChatService,
    private val chatBlockService: ChatBlockService,
    private val chatReportService: ChatReportService,
    private val chatReportController: ChatReportController,
    private val userWithdrawalService: UserWithdrawalService,
    private val chatbotAssigneeSelector: ChatbotAssigneeSelector,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private var sequence = 0

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, provider: AuthProvider = AuthProvider.DATAGSM, studentCouncil: Boolean? = null): User = tx {
        User(
            email = "user-$runId-${sequence++}@gsm.hs.kr",
            name = "사용자",
            provider = provider,
            providerId = "pid-$runId-$sequence",
            role = role,
            adminType = if (role == Role.ADMIN) AdminType.STAFF else null,
            studentCouncil = studentCouncil,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    // 필터처럼 트랜잭션 밖에서 읽은(준영속) 계정을 넘긴다.
    private fun detached(id: Long): User = tx { requireNotNull(entityManager.find(User::class.java, id)) }

    private fun count(jpql: String, id: Long): Long = tx {
        entityManager.createQuery(jpql, Long::class.javaObjectType).setParameter("id", id).singleResult
    }

    private fun send(user: User, roomId: Long, content: String) = chatService.sendMessage(user, roomId, ChatMessageSendRequest(content))

    @Test
    fun `학생과 선생님은 서로 차단할 수 있고 차단 중에는 양쪽 모두 메시지를 보내거나 새 방을 만들 수 없다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id))).room

        val first = chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(teacher.id)))
        val second = chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(teacher.id)))
        assertTrue(first.created)
        assertFalse(second.created)

        assertFailsWith<ChatException.Blocked> { send(student, room.id, "안녕하세요") }
        assertFailsWith<ChatException.Blocked> { send(teacher, room.id, "안녕하세요") }

        val studentView = chatService.getRoom(student, room.id)
        val teacherView = chatService.getMyRooms(teacher).rooms.single { it.id == room.id }
        assertTrue(studentView.blocked && studentView.blockedByMe)
        assertTrue(teacherView.blocked && !teacherView.blockedByMe)
        assertEquals(listOf(teacher.id), chatBlockService.getMyBlocks(student).blocks.map { it.user.id })

        chatBlockService.unblock(student, requireNotNull(teacher.id))
        assertEquals("다시 연락드려요", send(teacher, room.id, "다시 연락드려요").content)
        assertFalse(chatService.getRoom(student, room.id).blocked)
    }

    @Test
    fun `차단 중인 상대와는 새 채팅방을 만들 수 없다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        chatBlockService.block(teacher, ChatBlockRequest(userId = requireNotNull(student.id)))

        assertFailsWith<ChatException.Blocked> {
            chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id)))
        }
    }

    @Test
    fun `관리자가 낀 조합이나 자기 자신은 차단할 수 없다`() {
        val student = newUser(Role.STUDENT)
        val admin = newUser(Role.ADMIN, AuthProvider.GOOGLE)

        assertFailsWith<ChatException.NotBlockable> { chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(admin.id))) }
        assertFailsWith<ChatException.NotBlockable> { chatBlockService.block(admin, ChatBlockRequest(userId = requireNotNull(student.id))) }
        assertFailsWith<ChatException.SelfBlock> { chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(student.id))) }
    }

    @Test
    fun `학생회 상담 상대는 양쪽 모두 차단할 수 있고 차단 중에는 그 방에서 메시지를 보내지 못하고 학생회 연계로도 다시 연결되지 않는다`() {
        val student = newUser(Role.STUDENT)
        val council = newUser(Role.STUDENT, studentCouncil = true)
        val room = chatService.createOrGetHandoffRoom(student, council, ChatRoomType.COUNCIL).room
        send(student, room.id, "택배가 안 보여요")
        // 차단 전에는 이미 방이 있는 이 학생회 학생에게 다시 연결된다.
        assertEquals(council.id, chatbotAssigneeSelector.select(student, ChatbotHandoffTarget.STUDENT_COUNCIL).id)

        assertTrue(chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(council.id))).created)

        assertFailsWith<ChatException.Blocked> { send(student, room.id, "다시 보내요") }
        assertFailsWith<ChatException.Blocked> { send(council, room.id, "확인했어요") }
        assertTrue(chatService.getRoom(student, room.id).blockedByMe)
        val reselected = try {
            chatbotAssigneeSelector.select(student, ChatbotHandoffTarget.STUDENT_COUNCIL).id
        } catch (e: ChatbotException.NoAssignee) {
            null
        }
        assertNotEquals(council.id, reselected)

        chatBlockService.unblock(student, requireNotNull(council.id))
        // 학생회 학생 쪽에서도 상담 상대를 차단할 수 있다.
        assertTrue(chatBlockService.block(council, ChatBlockRequest(userId = requireNotNull(student.id))).created)
        assertFailsWith<ChatException.Blocked> { send(student, room.id, "다시 보내요") }
    }

    @Test
    fun `방이 없어도 학생은 지금 학생회인 학생을 차단할 수 있지만 학생회와 관계없는 학생끼리는 차단할 수 없다`() {
        val student = newUser(Role.STUDENT, AuthProvider.GOOGLE)
        val council = newUser(Role.STUDENT, studentCouncil = true)
        val other = newUser(Role.STUDENT)

        assertTrue(chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(council.id))).created)
        assertTrue(chatBlockService.block(council, ChatBlockRequest(userId = requireNotNull(other.id))).created)
        assertFailsWith<ChatException.NotBlockable> { chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(other.id))) }
    }

    @Test
    fun `상대 메시지만 한 번 신고할 수 있고 관리자가 처리 완료와 함께 숨기면 참여자에게는 가려진다`() {
        val student = newUser(Role.STUDENT)
        val admin = newUser(Role.ADMIN, AuthProvider.GOOGLE)
        val outsider = newUser(Role.STUDENT)
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(admin.id))).room
        val mine = send(student, room.id, "제 택배 어디 있나요?")
        val abusive = send(admin, room.id, "부적절한 메시지")

        val request = ChatMessageReportRequest(reason = ChatReportReason.ABUSE, detail = "  욕설입니다  ")
        val report = chatReportService.report(student, abusive.id, request)
        assertEquals(ChatReportStatus.RECEIVED, report.status)
        assertFailsWith<ChatException.AlreadyReported> { chatReportService.report(student, abusive.id, request) }
        assertFailsWith<ChatException.OwnMessageReport> { chatReportService.report(student, mine.id, request) }
        assertFailsWith<ChatException.NotParticipant> { chatReportService.report(outsider, abusive.id, request) }
        assertFailsWith<ChatException.MessageNotFound> { chatReportService.report(student, -1L, request) }

        assertFailsWith<ChatException.InvalidReportProcess> {
            chatReportService.process(admin, report.id, ChatReportProcessRequest(ChatReportStatus.REJECTED, hideMessage = true))
        }
        val processed = chatReportService.process(admin, report.id, ChatReportProcessRequest(ChatReportStatus.RESOLVED, hideMessage = true))

        assertEquals(ChatReportStatus.RESOLVED, processed.status)
        assertEquals("욕설입니다", processed.detail)
        assertEquals("부적절한 메시지", processed.message.content)
        assertTrue(processed.message.hidden)
        assertNotNull(processed.processedAt)

        val shown = chatService.getMessages(student, room.id, null, null).messages.single { it.id == abusive.id }
        assertTrue(shown.hidden)
        assertEquals(ChatMessage.HIDDEN_CONTENT, shown.content)
        assertEquals(ChatMessage.HIDDEN_CONTENT, chatService.getRoom(student, room.id).lastMessage)
        assertTrue(chatReportService.getReports(ChatReportStatus.RESOLVED).reports.any { it.id == report.id })
        assertTrue(chatReportService.getReports(ChatReportStatus.RECEIVED).reports.none { it.id == report.id })
    }

    @Test
    fun `숨긴 메시지 뒤에 새 메시지가 있으면 미리보기와 읽음 상태를 건드리지 않고 접수로 되돌리면 처리자가 비워진다`() {
        val student = newUser(Role.STUDENT)
        val admin = newUser(Role.ADMIN, AuthProvider.GOOGLE)
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(admin.id))).room
        val abusive = send(admin, room.id, "부적절한 메시지")
        send(admin, room.id, "새 메시지")
        chatService.markAsRead(student, room.id)
        val report = chatReportService.report(student, abusive.id, ChatMessageReportRequest(reason = ChatReportReason.ABUSE))

        chatReportService.process(admin, report.id, ChatReportProcessRequest(ChatReportStatus.RESOLVED, hideMessage = true))

        val shown = chatService.getMessages(student, room.id, null, null).messages.single { it.id == abusive.id }
        assertTrue(shown.hidden)
        assertTrue(shown.isRead)
        assertEquals("새 메시지", chatService.getRoom(student, room.id).lastMessage)

        val reverted = chatReportService.process(admin, report.id, ChatReportProcessRequest(ChatReportStatus.RECEIVED))
        assertEquals(ChatReportStatus.RECEIVED, reverted.status)
        assertEquals(null, reverted.processedByName)
        assertEquals(null, reverted.processedAt)
        assertTrue(reverted.message.hidden)
    }

    @Test
    @WithMockUser(roles = ["STUDENT"])
    fun `관리자가 아니면 채팅 신고 목록을 볼 수 없다`() {
        assertFailsWith<AccessDeniedException> { chatReportController.getReports(null) }
    }

    @Test
    fun `두 참여자가 모두 탈퇴하면 신고된 메시지가 있는 채팅방과 차단도 함께 지워진다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id))).room
        val message = send(teacher, room.id, "부적절한 메시지")
        chatReportService.report(student, message.id, ChatMessageReportRequest(reason = ChatReportReason.SPAM))
        chatBlockService.block(student, ChatBlockRequest(userId = requireNotNull(teacher.id)))

        userWithdrawalService.withdraw(detached(requireNotNull(teacher.id)))
        // 먼저 탈퇴한 쪽이 관련된 차단은 지워지고, 상대가 남아 있어 방과 신고는 남는다.
        assertEquals(0L, count("select count(b) from ChatBlock b where b.blocked.id = :id", requireNotNull(teacher.id)))
        assertEquals(1L, count("select count(r) from ChatMessageReport r where r.message.id = :id", message.id))

        userWithdrawalService.withdraw(detached(requireNotNull(student.id)))
        assertEquals(0L, count("select count(r) from ChatMessageReport r where r.message.id = :id", message.id))
        assertEquals(0L, count("select count(c) from ChatRoom c where c.id = :id", room.id))
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            val ownRooms = "(select c.id from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids)"
            listOf(
                "delete from ChatMessageReport r where r.reporter.id in :ids or r.message.id in (select m.id from ChatMessage m where m.room.id in $ownRooms)",
                "delete from ChatBlock b where b.blocker.id in :ids or b.blocked.id in :ids",
                "delete from ChatMessage m where m.room.id in $ownRooms",
                "delete from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }
}
