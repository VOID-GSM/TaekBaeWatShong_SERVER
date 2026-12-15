package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.service.ChatService
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotMessageSendRequest
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 챗봇 연계의 잠금·트랜잭션·쿼리를 확인한다.
 * 채팅방 insert는 별도 트랜잭션(REQUIRES_NEW)이라, 연계 트랜잭션이 users 행을 잠그면 스스로를 기다리게 된다. mock으로는 드러나지 않는다.
 * LlmClient는 mock이라 실제 네트워크 호출이 없다.
 */
@SpringBootTest
class ChatbotHandoffIntegrationTest @Autowired constructor(
    private val chatbotService: ChatbotService,
    private val chatbotHandoffService: ChatbotHandoffService,
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val chatbotMessageRepository: ChatbotMessageRepository,
    private val chatService: ChatService,
    private val userWithdrawalService: UserWithdrawalService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    @MockBean
    private lateinit var llmClient: LlmClient

    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private var sequence = 0

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null, studentCouncil: Boolean? = null): User = tx {
        User(
            email = "chatbot-$runId-${sequence++}@gsm.hs.kr",
            name = "챗봇-$runId-$sequence",
            provider = AuthProvider.DATAGSM,
            providerId = "pid-chatbot-$runId-$sequence",
            role = role,
            adminType = adminType,
            studentCouncil = studentCouncil,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun stubLlm(vararg results: LlmResult) {
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenReturn(results.first(), *results.drop(1).toTypedArray())
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            listOf(
                "delete from ChatbotMessage m where m.session.id in (select s.id from ChatbotSession s where s.user.id in :ids)",
                "delete from ChatbotSession s where s.user.id in :ids",
                "delete from ChatMessage m where m.sender.id in :ids",
                "delete from ChatRoom r where r.participantLow.id in :ids or r.participantHigh.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }

    @Test
    fun `학생부와 학생회로 연계하면 방이 생기고 요약이 학생 명의로 남는다`() {
        val student = newUser(Role.STUDENT)
        newUser(Role.ADMIN, AdminType.STAFF)
        newUser(Role.STUDENT, studentCouncil = true)

        listOf(
            ChatbotHandoffTarget.STUDENT_AFFAIRS to ChatRoomType.STAFF,
            ChatbotHandoffTarget.STUDENT_COUNCIL to ChatRoomType.COUNCIL,
        ).forEach { (target, roomType) ->
            val session = chatbotService.createSession(student)

            val response = chatbotHandoffService.handoff(student, session.id, ChatbotHandoffRequest(target, "요약입니다"))

            assertEquals(ChatbotSessionStatus.HANDED_OFF, response.session.status)
            assertEquals(roomType, response.room.type)
            val message = chatService.getMessages(student, response.room.id, null, null).messages.single()
            assertEquals("[챗봇 상담 요약]\n요약입니다", message.content)
            val repeated = chatbotHandoffService.handoff(student, session.id, ChatbotHandoffRequest(target))
            assertTrue(repeated.alreadyHandedOff)
            assertEquals(1, chatService.getMessages(student, response.room.id, null, null).messages.size)
        }
        assertEquals(2, chatService.getMyRooms(student).rooms.size)
    }

    @Test
    fun `같은 상담을 동시에 두 번 연계해도 요약은 한 번만 보낸다`() {
        val student = newUser(Role.STUDENT)
        newUser(Role.ADMIN, AdminType.STAFF)
        val sessionId = chatbotService.createSession(student).id
        val executor = Executors.newFixedThreadPool(2)

        val responses = try {
            val task = Callable {
                chatbotHandoffService.handoff(student, sessionId, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, "요약"))
            }
            executor.invokeAll(listOf(task, task)).map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }

        assertEquals(listOf(false, true), responses.map { it.alreadyHandedOff }.sorted())
        assertEquals(1, responses.map { it.room.id }.distinct().size)
        assertEquals(1, chatService.getMessages(student, responses.first().room.id, null, null).messages.size)
    }

    @Test
    fun `질문과 답변을 저장하고 LLM을 부른 답변만 하루 사용량으로 센다`() {
        val student = newUser(Role.STUDENT)
        val sessionId = chatbotService.createSession(student).id
        stubLlm(
            LlmResult.Success("답변입니다.", emptyList()),
            LlmResult.Failure(ChatbotFallbackReason.NOT_CONFIGURED, llmCalled = false),
        )

        chatbotService.sendMessage(student, sessionId, ChatbotMessageSendRequest("첫 질문"))
        val fallback = chatbotService.sendMessage(student, sessionId, ChatbotMessageSendRequest("둘째 질문"))

        assertEquals(ChatbotFallbackReason.NOT_CONFIGURED, fallback.reply.fallbackReason)
        assertEquals(
            listOf(ChatbotMessageRole.USER, ChatbotMessageRole.ASSISTANT, ChatbotMessageRole.USER, ChatbotMessageRole.ASSISTANT),
            chatbotService.getMessages(student, sessionId).messages.map { it.role },
        )
        assertEquals(1L, chatbotMessageRepository.countLlmRepliesSince(student, LocalDate.now().atStartOfDay()))
    }

    @Test
    fun `챗봇 테이블의 enum 컬럼은 VARCHAR로 만들어진다`() {
        val enumColumns = listOf(
            "chatbot_messages" to "role",
            "chatbot_messages" to "fallback_reason",
            "chatbot_messages" to "handoff_target",
            "chatbot_sessions" to "status",
            "chatbot_sessions" to "handoff_target",
        )
        enumColumns.forEach { (table, column) ->
            val dataType = entityManager.createNativeQuery(
                """
                SELECT DATA_TYPE FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :table AND COLUMN_NAME = :column
                """.trimIndent(),
            ).setParameter("table", table).setParameter("column", column).singleResult
            val typeName = if (dataType is ByteArray) String(dataType) else dataType.toString()
            assertEquals("varchar", typeName.lowercase(), "$table.$column")
        }
    }

    @Test
    fun `담당자별 연계 수를 세고 학생이 탈퇴하면 챗봇 기록을 지운다`() {
        val student = newUser(Role.STUDENT)
        newUser(Role.ADMIN, AdminType.STAFF)
        val sessionId = chatbotService.createSession(student).id
        stubLlm(LlmResult.Success("답변", emptyList()))
        chatbotService.sendMessage(student, sessionId, ChatbotMessageSendRequest("질문"))
        val handoff = chatbotHandoffService.handoff(student, sessionId, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS))
        val assigneeId = requireNotNull(handoff.room.partner.id)
        val countsOf = { since: LocalDateTime ->
            chatbotSessionRepository.countHandoffsByAssignee(listOf(assigneeId), since).sumOf { it.handoffCount }
        }
        assertTrue(countsOf(LocalDateTime.now().minusDays(1)) >= 1)
        assertEquals(0, countsOf(LocalDateTime.now().plusDays(1)))

        userWithdrawalService.withdraw(student)

        assertNull(chatbotSessionRepository.findWithUserById(sessionId))
        assertEquals(0L, chatbotMessageRepository.countLlmRepliesSince(student, LocalDate.now().atStartOfDay()))
    }
}
