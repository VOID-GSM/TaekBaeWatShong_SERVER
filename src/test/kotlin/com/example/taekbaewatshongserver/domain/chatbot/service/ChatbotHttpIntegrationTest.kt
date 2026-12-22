package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.zaxxer.hikari.HikariDataSource
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.transaction.support.TransactionTemplate
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 실제 서블릿 컨테이너와 MySQL(CI의 mysql:8.0 서비스)로 요청 전체와 동시 요청을 확인한다.
 * open-in-view는 MVC 요청에서만 동작하므로, 커넥션 점유는 서비스를 직접 부르는 테스트로는 드러나지 않는다.
 * LlmClient는 mock이라 실제 네트워크 호출이 없다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatbotHttpIntegrationTest @Autowired constructor(
    private val chatbotService: ChatbotService,
    private val chatbotHandoffService: ChatbotHandoffService,
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val chatbotMessageRepository: ChatbotMessageRepository,
    private val userWithdrawalService: UserWithdrawalService,
    private val userRepository: UserRepository,
    private val jwtTokenProvider: JwtTokenProvider,
    private val objectMapper: ObjectMapper,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    private val dataSource: DataSource,
    @LocalServerPort private val port: Int,
) {
    @MockBean
    private lateinit var llmClient: LlmClient

    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val executor = Executors.newCachedThreadPool()
    private val http = HttpClient.newHttpClient()

    private val activeConnections: Int
        get() = dataSource.unwrap(HikariDataSource::class.java).hikariPoolMXBean.activeConnections

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role = Role.STUDENT, adminType: AdminType? = null, studentCouncil: Boolean? = null): User = tx {
        User(
            email = "http-$runId-${userIds.size}@gsm.hs.kr",
            name = "챗봇-$runId-${userIds.size}",
            provider = AuthProvider.DATAGSM,
            role = role,
            adminType = adminType,
            studentCouncil = studentCouncil,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun call(user: User, method: String, path: String, body: String? = null): Pair<Int, JsonNode> {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}")
            .method(method, publisher)
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.statusCode() to objectMapper.readTree(response.body().ifBlank { "{}" })
    }

    private fun ask(user: User, sessionId: Long) = call(user, "POST", "/chatbot/sessions/$sessionId/messages", """{"content":"질문"}""")

    private fun <T> async(block: () -> T): Future<T> = executor.submit(Callable { block() })

    private fun <T> Future<T>.await(): T = get(20, TimeUnit.SECONDS)

    @AfterEach
    fun cleanUp() {
        executor.shutdownNow()
        if (userIds.isEmpty()) return
        tx {
            listOf(
                "delete from ChatbotMessage m where m.session.id in (select s.id from ChatbotSession s where s.user.id in :ids)",
                "delete from ChatbotSession s where s.user.id in :ids or s.assignee.id in :ids",
                "delete from ChatMessage m where m.sender.id in :ids",
                "delete from ChatRoom r where r.participantLow.id in :ids or r.participantHigh.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }

    @Test
    fun `LLM 응답을 기다리는 동안 DB 커넥션을 쥐지 않는다`() {
        val students = (1..10).map { newUser() }.map { it to chatbotService.createSession(it).id }
        val waiting = CountDownLatch(students.size)
        val release = CountDownLatch(1)
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenAnswer {
            waiting.countDown()
            release.await(15, TimeUnit.SECONDS)
            LlmResult.Success("답", emptyList())
        }

        val responses = students.map { (student, sessionId) -> async { ask(student, sessionId) } }
        try {
            assertTrue(waiting.await(15, TimeUnit.SECONDS), "질문 10건이 모두 LLM 호출까지 가지 못했다")
            assertEquals(0, activeConnections)
        } finally {
            release.countDown()
        }

        assertEquals(List(10) { 201 }, responses.map { it.await().first })
    }

    @Test
    fun `답변을 기다리는 동안 연계되면 응답에 최신 상담 상태가 온다`() {
        val student = newUser()
        newUser(Role.ADMIN, AdminType.STAFF)
        val sessionId = chatbotService.createSession(student).id
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenAnswer {
            chatbotHandoffService.handoff(student, sessionId, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, "요약"))
            LlmResult.Success("답", emptyList())
        }

        val (status, body) = ask(student, sessionId)

        assertEquals(201, status)
        assertEquals("HANDED_OFF", body["session"]["status"].asText())
        assertFalse(body["session"]["handoffAvailable"].asBoolean())
    }

    @Test
    fun `한 학생이 동시에 질문하면 하나만 처리하고 나머지는 409다`() {
        val student = newUser()
        val sessionId = chatbotService.createSession(student).id
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenAnswer {
            waiting.countDown()
            release.await(15, TimeUnit.SECONDS)
            LlmResult.Success("답", emptyList())
        }

        val first = async { ask(student, sessionId) }
        try {
            assertTrue(waiting.await(15, TimeUnit.SECONDS))
            (1..8).map { async { ask(student, sessionId) } }.forEach {
                val (status, body) = it.await()
                assertEquals(409, status)
                assertEquals("이전 질문에 답변하는 중입니다. 답변을 받은 뒤 다시 질문해주세요.", body["message"].asText())
            }
        } finally {
            release.countDown()
        }

        assertEquals(201, first.await().first)
        assertEquals(1L, chatbotMessageRepository.countLlmRepliesSince(student, LocalDate.now().atStartOfDay()))
        assertEquals(201, ask(student, sessionId).first)
    }

    @Test
    fun `학생회 학생이 학생부 관리자가 되어도 기존 방으로 연계하고 보고 보낼 수 있다`() {
        val student = newUser()
        val council = newUser(studentCouncil = true)
        val roomId = tx {
            val (low, high) = listOf(student, council).map { entityManager.getReference(User::class.java, it.id) }
            ChatRoom.of(ChatRoomType.COUNCIL, low, high).also { entityManager.persist(it) }.id
        }
        tx { entityManager.find(User::class.java, council.id).promoteToAdmin(AdminType.STAFF) }
        val messagesPath = "/chat/rooms/$roomId/messages"

        // 기존 화면에서 직접 열어도 같은 방이다.
        assertEquals(roomId, call(student, "POST", "/chat/rooms", """{"partnerId":${council.id}}""").second["id"].asLong())
        listOf(student, council).forEach { viewer ->
            assertEquals(listOf(roomId), call(viewer, "GET", "/chat/rooms").second["rooms"].map { it["id"].asLong() })
            assertEquals(201, call(viewer, "POST", messagesPath, """{"content":"안녕하세요"}""").first)
            assertEquals(200, call(viewer, "GET", messagesPath).first)
        }

        val sessionId = chatbotService.createSession(student).id
        val (status, body) = withOnlyStaff(council) {
            call(student, "POST", "/chatbot/sessions/$sessionId/handoff", """{"target":"STUDENT_AFFAIRS"}""")
        }
        assertEquals(200, status, body.toString())
        assertEquals(roomId, body["room"]["id"].asLong())
    }

    /** 다른 담당자가 뽑히지 않도록, DB에 남아 있을 수 있는 다른 STAFF 관리자의 유형을 잠시 비웠다가 되돌린다. */
    private fun <T> withOnlyStaff(staff: User, block: () -> T): T {
        val otherIds = userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)
            .mapNotNull { it.id }
            .filter { it != staff.id }
        fun changeType(type: AdminType?) = tx { otherIds.forEach { entityManager.find(User::class.java, it).adminType = type } }
        changeType(null)
        return try {
            block()
        } finally {
            changeType(AdminType.STAFF)
        }
    }

    @Test
    fun `연계가 상담을 잠근 동안 탈퇴는 users 행을 잡지 않고 기다린다`() {
        val student = newUser()
        val studentId = requireNotNull(student.id)
        val sessionId = chatbotService.createSession(student).id

        val withdrawal = tx {
            // 연계의 첫 단계와 같은 잠금
            assertNotNull(chatbotSessionRepository.findByIdForUpdate(sessionId))
            val pending = async { userWithdrawalService.withdraw(student) }
            Thread.sleep(1000)
            assertFalse(pending.isDone)
            // ChatRoomCreator의 insert가 외래 키 확인에서 거는 users 공유 잠금과 같다. 탈퇴가 먼저 쥐고 있으면 여기서 멈춘다.
            val shared = async { tx { userRepository.findAllByIdInForShare(listOf(studentId)).size } }
            assertEquals(1, shared.get(5, TimeUnit.SECONDS))
            pending
        }

        withdrawal.await()
        assertTrue(userRepository.findById(studentId).get().isWithdrawn)
    }

    @Test
    fun `같은 학생이 연계와 탈퇴를 동시에 해도 멈추지 않고 챗봇 기록이 남지 않는다`() {
        newUser(Role.ADMIN, AdminType.STAFF)
        repeat(10) {
            val student = newUser()
            val sessionId = chatbotService.createSession(student).id
            val start = CountDownLatch(1)
            val handoff = async {
                start.await()
                runCatching {
                    chatbotHandoffService.handoff(student, sessionId, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, "요약"))
                }
            }
            val withdrawal = async {
                start.await()
                userWithdrawalService.withdraw(student)
            }

            start.countDown()

            withdrawal.await()
            // 탈퇴가 먼저면 상담이 없어 실패한다. 교착이나 잠금 대기 시간 초과로 실패하면 안 된다.
            val failure = handoff.await().exceptionOrNull()
            assertTrue(failure == null || failure is ChatbotException.SessionNotFound, "$failure")
            assertTrue(userRepository.findById(requireNotNull(student.id)).get().isWithdrawn)
            assertFalse(chatbotSessionRepository.existsById(sessionId))
        }
    }

    @Test
    fun `연계하는 동안 새 상담을 시작해도 HANDED_OFF를 덮어쓰지 않는다`() {
        val student = newUser()
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val sessionId = chatbotService.createSession(student).id

        val created = tx {
            val session = requireNotNull(chatbotSessionRepository.findByIdForUpdate(sessionId))
            val pending = async { chatbotService.createSession(student).id }
            Thread.sleep(1000)
            assertFalse(pending.isDone)
            val assignee = entityManager.getReference(User::class.java, staff.id)
            session.handOff(ChatbotHandoffTarget.STUDENT_AFFAIRS, assignee, 777L, LocalDateTime.now())
            pending
        }

        val newSessionId = created.await()
        val handedOff = requireNotNull(chatbotSessionRepository.findWithUserById(sessionId))
        assertEquals(ChatbotSessionStatus.HANDED_OFF, handedOff.status)
        assertEquals(777L, handedOff.chatRoomId)
        assertEquals(newSessionId, chatbotService.getActiveSession(student).session?.id)
    }

    @Test
    fun `새 상담을 동시에 시작해도 교착되지 않고 ACTIVE 상담은 하나만 남는다`() {
        repeat(10) {
            val student = newUser()
            val start = CountDownLatch(1)
            val requests = (1..4).map {
                async {
                    start.await()
                    call(student, "POST", "/chatbot/sessions")
                }
            }

            start.countDown()

            val responses = requests.map { it.await() }
            assertEquals(List(4) { 201 }, responses.map { it.first })
            val activeIds = chatbotSessionRepository.findIdsByUserAndStatus(student, ChatbotSessionStatus.ACTIVE)
            assertEquals(1, activeIds.size)
            assertEquals(activeIds.single(), chatbotService.getActiveSession(student).session?.id)
        }
    }
}
