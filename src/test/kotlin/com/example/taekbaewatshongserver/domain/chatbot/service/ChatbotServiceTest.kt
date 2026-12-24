package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotMessageSendRequest
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.report.service.ReportService
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.security.access.AccessDeniedException
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatbotServiceTest {

    private val student = User(
        id = 1L,
        email = "kim2301@gsm.hs.kr",
        name = "김학생",
        provider = AuthProvider.DATAGSM,
        role = Role.STUDENT,
        studentNumber = "2301",
    )
    private val other = User(id = 2L, email = "other@gsm.hs.kr", name = "남학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    private val sessionRepository: ChatbotSessionRepository = mock(ChatbotSessionRepository::class.java)
    private val messageRepository: ChatbotMessageRepository = mock(ChatbotMessageRepository::class.java)
    private val userRepository: UserRepository = mock(UserRepository::class.java)
    private val parcelService: ParcelService = mock(ParcelService::class.java)
    private val llmClient: LlmClient = mock(LlmClient::class.java)
    private val objectMapper = Jackson2ObjectMapperBuilder.json()
        .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .build<ObjectMapper>()

    private val session = ChatbotSession(id = 10L, user = student)
    private val savedMessages = mutableListOf<ChatbotMessage>()

    init {
        `when`(userRepository.findByIdForUpdate(1L)).thenReturn(student)
        `when`(sessionRepository.findWithUserById(10L)).thenReturn(session)
        `when`(sessionRepository.findById(10L)).thenReturn(Optional.of(session))
        `when`(messageRepository.save(anyOf(ChatbotMessage::class.java))).thenAnswer { invocation ->
            withId(invocation.getArgument(0), savedMessages.size + 100L).also { savedMessages += it }
        }
        `when`(messageRepository.findById(anyLong())).thenAnswer { invocation ->
            Optional.ofNullable(savedMessages.firstOrNull { it.id == invocation.getArgument<Long>(0) })
        }
        `when`(messageRepository.findTop20BySessionAndFallbackReasonIsNullOrderByIdDesc(session)).thenAnswer {
            savedMessages.filter { it.fallbackReason == null }.sortedByDescending { it.id }.take(20)
        }
    }

    private fun service(properties: ChatbotProperties = ChatbotProperties(llm = ChatbotProperties.Llm(apiKey = "key"))) = ChatbotService(
        chatbotSessionStore = ChatbotSessionStore(sessionRepository, messageRepository, userRepository, properties),
        boundedLlmCaller = BoundedLlmCaller(llmClient, properties),
        chatbotToolExecutor = ChatbotToolExecutor(parcelService, mock(ReportService::class.java), objectMapper),
        chatbotInFlightGuard = ChatbotInFlightGuard(),
        properties = properties,
    )

    private fun withId(message: ChatbotMessage, id: Long) = ChatbotMessage(
        id = id,
        session = message.session,
        role = message.role,
        content = message.content,
        llmCalled = message.llmCalled,
        fallbackReason = message.fallbackReason,
        handoffSuggested = message.handoffSuggested,
        handoffTarget = message.handoffTarget,
        handoffSummary = message.handoffSummary,
        createdAt = message.createdAt,
    )

    private fun ask(content: String = "  내 택배 어디 있어요?  ", service: ChatbotService = service()) = service.sendMessage(student, 10L, ChatbotMessageSendRequest(content))

    private fun stubLlm(vararg results: LlmResult) {
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenReturn(results.first(), *results.drop(1).toTypedArray())
    }

    private fun capturedRequests(times: Int): List<LlmRequest> {
        val captor: ArgumentCaptor<LlmRequest> = ArgumentCaptor.forClass(LlmRequest::class.java)
        verify(llmClient, times(times)).complete(captureOf(captor))
        return captor.allValues
    }

    private fun toolCall(name: String, arguments: String = "{}", id: String = "call-$name") = LlmToolCall(id, name, arguments)

    @Test
    fun `정상 답변은 질문을 다듬어 저장하고 LLM 답변을 저장한다`() {
        stubLlm(LlmResult.Success("A 구역에서 찾을 수 있어요.", emptyList()))

        val response = ask()

        assertEquals("내 택배 어디 있어요?", response.userMessage.content)
        assertEquals(ChatbotMessageRole.USER, response.userMessage.role)
        assertEquals("A 구역에서 찾을 수 있어요.", response.reply.content)
        assertNull(response.reply.fallbackReason)
        assertNull(response.reply.handoffSuggestion)
        assertTrue(savedMessages.last().llmCalled)
        assertEquals(ChatbotSessionStatus.ACTIVE, response.session.status)

        val request = capturedRequests(1).single()
        assertTrue(request.allowToolCalls)
        assertEquals(3, request.tools.size)
        assertEquals(LlmMessage.System(ChatbotPrompt.SYSTEM), request.messages.first())
        assertEquals(LlmMessage.User("내 택배 어디 있어요?"), request.messages.last())
    }

    @Test
    fun `도구 호출 결과를 붙여 다시 부르고 도구 결과에는 이름·학번·이메일이 없다`() {
        `when`(parcelService.getMyParcels(student, null)).thenReturn(
            ParcelListResponse(
                listOf(
                    ParcelResponse(
                        id = 1L,
                        deliveryCompany = "CJ",
                        invoiceNumber = "123456789012",
                        alias = student.name,
                        ownerName = student.name,
                        status = ParcelStatus.ARRIVED,
                        deliveryStage = DeliveryStage.DELIVERED,
                        arrivedAt = LocalDateTime.now().minusHours(2),
                        unclaimedDays = 0,
                        elapsedSeconds = 7200,
                        isOverdue = false,
                        createdAt = LocalDateTime.now().minusDays(1),
                    ),
                ),
            ),
        )
        stubLlm(
            LlmResult.Success(null, listOf(toolCall("get_my_parcels"))),
            LlmResult.Success("도착해 보관 중이에요.", emptyList()),
        )

        val response = ask()

        assertEquals("도착해 보관 중이에요.", response.reply.content)
        val second = capturedRequests(2)[1]
        assertEquals(LlmMessage.Assistant(null, listOf(toolCall("get_my_parcels"))), second.messages[second.messages.size - 2])
        val toolMessage = second.messages.last() as LlmMessage.Tool
        assertEquals("call-get_my_parcels", toolMessage.toolCallId)
        assertTrue(toolMessage.content.contains("\"invoiceSuffix\":\"9012\""))
        second.messages.forEach { message ->
            val text = message.toString()
            listOf(student.name, student.email, "2301").forEach { assertFalse(text.contains(it), "LLM 요청에 개인정보($it)가 있다: $text") }
        }
        // 도구 호출 중간 메시지는 저장하지 않는다
        assertEquals(listOf(ChatbotMessageRole.USER, ChatbotMessageRole.ASSISTANT), savedMessages.map { it.role })
    }

    @Test
    fun `LLM 실패는 예외 없이 대체 답변으로 저장하고 연결 버튼 신호를 준다`() {
        listOf(
            LlmResult.Failure(ChatbotFallbackReason.NOT_CONFIGURED, llmCalled = false),
            LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true),
            LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false),
            LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true),
            LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true),
            LlmResult.Failure(ChatbotFallbackReason.INVALID_RESPONSE, llmCalled = true),
        ).forEach { failure ->
            stubLlm(failure)

            val response = ask()

            assertEquals(failure.reason, response.reply.fallbackReason)
            assertEquals("지금은 답변이 어려워요. 담당자에게 연결할까요?", response.reply.content)
            assertNull(response.reply.handoffSuggestion?.target)
            assertNull(response.reply.handoffSuggestion?.summary)
            assertTrue(response.reply.handoffSuggestion != null)
            assertEquals(failure.llmCalled, savedMessages.last().llmCalled, "${failure.reason}")
        }
    }

    @Test
    fun `내용과 도구 호출이 모두 없는 응답은 INVALID_RESPONSE다`() {
        stubLlm(LlmResult.Success("   ", emptyList()))

        val response = ask()

        assertEquals(ChatbotFallbackReason.INVALID_RESPONSE, response.reply.fallbackReason)
        assertTrue(savedMessages.last().llmCalled)
    }

    @Test
    fun `LlmClient가 예외를 던져도 UPSTREAM_ERROR 대체 답변이 된다`() {
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenThrow(IllegalStateException("boom"))

        assertEquals(ChatbotFallbackReason.UPSTREAM_ERROR, ask().reply.fallbackReason)
    }

    @Test
    fun `일시적 서버 오류는 한 번 더 불러 답한다`() {
        stubLlm(
            LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = true),
            LlmResult.Success("다시 불러서 받은 답", emptyList()),
        )

        val response = ask()

        assertEquals("다시 불러서 받은 답", response.reply.content)
        assertNull(response.reply.fallbackReason)
        assertEquals(2, capturedRequests(2).size)
    }

    @Test
    fun `일시적 서버 오류는 질문 하나에 한 번만 다시 부른다`() {
        stubLlm(
            LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = true),
            LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = true),
            LlmResult.Success("세 번째 답", emptyList()),
        )

        val response = ask()

        assertEquals(ChatbotFallbackReason.UPSTREAM_ERROR, response.reply.fallbackReason)
        assertTrue(savedMessages.last().llmCalled)
        capturedRequests(2)
    }

    @Test
    fun `다시 불러도 같은 실패는 다시 부르지 않는다`() {
        stubLlm(LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true), LlmResult.Success("부르면 안 되는 답", emptyList()))

        assertEquals(ChatbotFallbackReason.UPSTREAM_ERROR, ask().reply.fallbackReason)
        capturedRequests(1)
    }

    @Test
    fun `다시 부른 요청도 서비스 전체 하루 호출 한도에 들어가고 한도를 다 쓰면 LLM을 부르지 않는다`() {
        val properties = ChatbotProperties(
            llm = ChatbotProperties.Llm(apiKey = "key", baseUrl = "https://openai.test/api/v1"),
            dailyGlobalLlmCallLimit = 3,
        )
        val clock = Clock.fixed(Instant.parse("2026-12-15T09:00:00Z"), ZoneOffset.UTC)
        val builder = RestClient.builder()
        val server = MockRestServiceServer.bindTo(builder).build()
        val endpoint = "https://openai.test/api/v1/chat/completions"
        server.expect(ExpectedCount.times(2), requestTo(endpoint)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
        server.expect(ExpectedCount.once(), requestTo(endpoint)).andRespond(
            withSuccess("""{"choices":[{"message":{"role":"assistant","content":"답"}}]}""", MediaType.APPLICATION_JSON),
        )
        val realClient = OpenAiLlmClient(properties, objectMapper, builder.build(), clock, ChatbotDailyLlmCallBudget(properties, clock))
        val service = ChatbotService(
            chatbotSessionStore = ChatbotSessionStore(sessionRepository, messageRepository, userRepository, properties),
            boundedLlmCaller = BoundedLlmCaller(realClient, properties),
            chatbotToolExecutor = ChatbotToolExecutor(parcelService, mock(ReportService::class.java), objectMapper),
            chatbotInFlightGuard = ChatbotInFlightGuard(),
            properties = properties,
        )

        // 첫 질문: 503 → 한 번 더 불러도 503. 요청 2회를 쓴다.
        val first = ask(service = service).reply
        assertEquals(ChatbotFallbackReason.UPSTREAM_ERROR, first.fallbackReason)
        assertTrue(savedMessages.last().llmCalled)

        // 두 번째 질문: 남은 1회로 답한다.
        assertEquals("답", ask(service = service).reply.content)

        // 세 번째 질문: 한도를 다 써서 요청을 보내지 않는다.
        val third = ask(service = service).reply
        assertEquals(ChatbotFallbackReason.RATE_LIMITED, third.fallbackReason)
        assertFalse(savedMessages.last().llmCalled)
        server.verify()
    }

    @Test
    fun `남은 예산이 짧으면 다시 부르지 않는다`() {
        val properties = ChatbotProperties(llm = ChatbotProperties.Llm(apiKey = "key"), replyTimeout = Duration.ofSeconds(2))
        stubLlm(LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = true), LlmResult.Success("답", emptyList()))

        assertEquals(ChatbotFallbackReason.UPSTREAM_ERROR, ask(service = service(properties)).reply.fallbackReason)
        capturedRequests(1)
    }

    @Test
    fun `프롬프트는 위치를 알려 주지 않고 해결 방법을 먼저 제안하게 한다`() {
        listOf("구역·선반에 있는지는 알려 주지 않습니다", "바로 연결하지 않습니다", "해 봤는데도 해결되지 않았다고 할 때", "마크다운 기호").forEach {
            assertTrue(ChatbotPrompt.SYSTEM.contains(it), it)
        }
        assertFalse(ChatbotPrompt.SYSTEM.contains("1번 선반"))
    }

    @Test
    fun `프롬프트는 회수를 앱의 수령 QR과 키오스크 흐름으로 안내한다`() {
        listOf("내 수령 QR을 택배함 키오스크에 보여 줍니다", "5분 뒤 만료", "자동으로 도착 처리됩니다", "'대리 수령인 지정'을 눌러", "'부탁받은 택배 보기'").forEach {
            assertTrue(ChatbotPrompt.SYSTEM.contains(it), it)
        }
        assertFalse(ChatbotPrompt.SYSTEM.contains("화면에서 운송장 바코드를 스캔하면"))
        assertFalse(ChatbotPrompt.SYSTEM.contains("아직 앱에 없습니다"))
    }

    @Test
    fun `최대 호출 횟수 안에 답이 안 나오면 TOOL_LIMIT이고 마지막 호출은 도구를 막는다`() {
        stubLlm(LlmResult.Success(null, listOf(toolCall("get_my_reports"))))

        val response = ask()

        assertEquals(ChatbotFallbackReason.TOOL_LIMIT, response.reply.fallbackReason)
        val requests = capturedRequests(3)
        assertEquals(listOf(true, true, false), requests.map { it.allowToolCalls })
    }

    @Test
    fun `질문 처리 예산을 넘기면 LLM을 더 부르지 않고 TIMEOUT이다`() {
        val properties = ChatbotProperties(llm = ChatbotProperties.Llm(apiKey = "key"), replyTimeout = Duration.ZERO)

        val response = ask(service = service(properties))

        assertEquals(ChatbotFallbackReason.TIMEOUT, response.reply.fallbackReason)
        assertFalse(savedMessages.last().llmCalled)
        verify(llmClient, never()).complete(anyOf(LlmRequest::class.java))
    }

    @Test
    fun `LLM이 예산보다 오래 걸리면 예산이 끝날 때 TIMEOUT으로 답한다`() {
        val properties = ChatbotProperties(llm = ChatbotProperties.Llm(apiKey = "key"), replyTimeout = Duration.ofMillis(800))
        // 첫 호출이 예산을 절반 쓴 뒤에도 두 번째 호출은 남은 시간만큼만 기다려야 한다.
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenAnswer {
            Thread.sleep(400)
            LlmResult.Success(null, listOf(toolCall("get_my_reports")))
        }.thenAnswer {
            Thread.sleep(10_000)
            LlmResult.Success("늦은 답", emptyList())
        }

        val startedAt = System.nanoTime()
        val response = ask(service = service(properties))
        val elapsed = Duration.ofNanos(System.nanoTime() - startedAt)

        assertEquals(ChatbotFallbackReason.TIMEOUT, response.reply.fallbackReason)
        assertTrue(savedMessages.last().llmCalled)
        assertTrue(elapsed < Duration.ofSeconds(4), "예산 0.8초인데 ${elapsed.toMillis()}ms 걸렸다")
    }

    @Test
    fun `답변하는 중에 온 두 번째 질문은 저장하지 않고 거절한다`() {
        val service = service()
        `when`(llmClient.complete(anyOf(LlmRequest::class.java))).thenAnswer {
            assertFailsWith<ChatbotException.QuestionInProgress> { ask("두 번째", service) }
            LlmResult.Success("답", emptyList())
        }.thenReturn(LlmResult.Success("다음 답", emptyList()))

        val response = ask("첫 번째", service)

        assertEquals("답", response.reply.content)
        assertEquals(listOf("첫 번째", "답"), savedMessages.map { it.content })
        // 끝난 뒤에는 다시 질문할 수 있다
        assertEquals("다음 답", ask("세 번째", service).reply.content)
    }

    @Test
    fun `질문이 예외로 끝나도 다음 질문을 막지 않는다`() {
        val service = service()
        assertFailsWith<ChatbotException.SessionNotFound> { service.sendMessage(student, 99L, ChatbotMessageSendRequest("질문")) }
        stubLlm(LlmResult.Success("답", emptyList()))

        assertEquals("답", ask(service = service).reply.content)
    }

    @Test
    fun `request_handoff를 부르면 답변에 연결 권유가 기록된다`() {
        stubLlm(
            LlmResult.Success(null, listOf(toolCall("request_handoff", """{"target":"STUDENT_AFFAIRS","summary":"택배 분실 상담"}"""))),
            LlmResult.Success("학생부 선생님께 연결해 드릴게요. 아래 버튼을 눌러주세요.", emptyList()),
        )

        val response = ask("택배를 잃어버렸어요. 선생님과 이야기하고 싶어요.")

        assertEquals(ChatbotHandoffTarget.STUDENT_AFFAIRS, response.reply.handoffSuggestion?.target)
        assertEquals("택배 분실 상담", response.reply.handoffSuggestion?.summary)
        assertNull(response.reply.fallbackReason)
        assertEquals(ChatbotSessionStatus.ACTIVE, response.session.status)
    }

    @Test
    fun `연결 권유 뒤 LLM이 실패해도 기록된 대상과 요약은 유지한다`() {
        stubLlm(
            LlmResult.Success(null, listOf(toolCall("request_handoff", """{"target":"STUDENT_AFFAIRS","summary":"요약"}"""))),
            LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true),
        )

        val reply = ask().reply

        assertEquals(ChatbotFallbackReason.TIMEOUT, reply.fallbackReason)
        assertEquals(ChatbotHandoffTarget.STUDENT_AFFAIRS, reply.handoffSuggestion?.target)
        assertEquals("요약", reply.handoffSuggestion?.summary)
    }

    @Test
    fun `하루 한도를 다 쓰면 LLM을 부르지 않고 DAILY_LIMIT 대체 답변이다`() {
        `when`(messageRepository.countLlmRepliesSince(eqOf(student), anyOf(LocalDateTime::class.java))).thenReturn(10L)

        val response = ask()

        assertEquals(ChatbotFallbackReason.DAILY_LIMIT, response.reply.fallbackReason)
        assertEquals("오늘 챗봇 질문 한도(10회)를 모두 사용했어요. 담당자에게 연결할까요?", response.reply.content)
        assertFalse(savedMessages.last().llmCalled)
        verify(llmClient, never()).complete(anyOf(LlmRequest::class.java))
    }

    @Test
    fun `LLM에는 대체 답변을 뺀 최근 10개 메시지만 보낸다`() {
        repeat(8) { index ->
            savedMessages += withId(ChatbotMessage.question(session, "질문$index"), index * 2L)
            savedMessages += withId(ChatbotMessage.reply(session, "답변$index", llmCalled = true), index * 2L + 1)
        }
        savedMessages += withId(
            ChatbotMessage.reply(session, "대체", llmCalled = false, fallbackReason = ChatbotFallbackReason.TIMEOUT, handoffSuggested = true),
            50L,
        )
        stubLlm(LlmResult.Success("답", emptyList()))

        ask("마지막 질문")

        val messages = capturedRequests(1).single().messages
        assertEquals(11, messages.size)
        assertTrue(messages.first() is LlmMessage.System)
        assertEquals(LlmMessage.User("마지막 질문"), messages.last())
        assertEquals(LlmMessage.Assistant("답변3"), messages[1])
        assertFalse(messages.any { it == LlmMessage.Assistant("대체") })
    }

    @Test
    fun `남의 상담에는 질문할 수 없다`() {
        assertFailsWith<AccessDeniedException> { service().sendMessage(other, 10L, ChatbotMessageSendRequest("질문")) }
        verify(messageRepository, never()).save(anyOf(ChatbotMessage::class.java))
    }

    @Test
    fun `없는 상담은 SessionNotFound다`() {
        assertFailsWith<ChatbotException.SessionNotFound> { service().sendMessage(student, 99L, ChatbotMessageSendRequest("질문")) }
    }

    @Test
    fun `끝났거나 연결된 상담에는 질문할 수 없다`() {
        session.close(LocalDateTime.now())

        assertFailsWith<ChatbotException.SessionNotActive> { ask() }
        verify(llmClient, never()).complete(anyOf(LlmRequest::class.java))
    }

    @Test
    fun `새 상담을 시작하면 기존 ACTIVE 상담을 닫는다`() {
        val previous = ChatbotSession(id = 5L, user = student)
        `when`(sessionRepository.findIdsByUserAndStatus(student, ChatbotSessionStatus.ACTIVE)).thenReturn(listOf(5L))
        `when`(sessionRepository.findAllByIdInForUpdate(listOf(5L))).thenReturn(listOf(previous))
        `when`(sessionRepository.save(anyOf(ChatbotSession::class.java))).thenAnswer { ChatbotSession(id = 11L, user = student) }

        val response = service().createSession(student)

        assertEquals(ChatbotSessionStatus.CLOSED, previous.status)
        assertTrue(previous.closedAt != null)
        assertEquals(11L, response.id)
        assertEquals(ChatbotSessionStatus.ACTIVE, response.status)
        assertTrue(response.handoffAvailable)
    }

    @Test
    fun `진행 중인 상담이 없으면 users 행을 잠그고 다시 확인한 뒤 새로 만든다`() {
        `when`(sessionRepository.save(anyOf(ChatbotSession::class.java))).thenAnswer { ChatbotSession(id = 11L, user = student) }

        val response = service().createSession(student)

        assertEquals(11L, response.id)
        val order = inOrder(userRepository, sessionRepository)
        order.verify(userRepository).findByIdForUpdate(1L)
        order.verify(sessionRepository).findFirstByUserAndStatusOrderByIdDesc(student, ChatbotSessionStatus.ACTIVE)
        order.verify(sessionRepository).save(anyOf(ChatbotSession::class.java))
    }

    @Test
    fun `잠근 뒤 다시 보니 동시 요청이 만든 ACTIVE 상담이 있으면 새로 만들지 않고 그것을 돌려준다`() {
        val concurrent = ChatbotSession(id = 12L, user = student)
        `when`(sessionRepository.findFirstByUserAndStatusOrderByIdDesc(student, ChatbotSessionStatus.ACTIVE)).thenReturn(concurrent)

        val response = service().createSession(student)

        assertEquals(12L, response.id)
        assertEquals(ChatbotSessionStatus.ACTIVE, concurrent.status)
        verify(sessionRepository, never()).save(anyOf(ChatbotSession::class.java))
    }

    @Test
    fun `상담을 먼저 잠근 뒤 users 행을 잠근다`() {
        val previous = ChatbotSession(id = 5L, user = student)
        `when`(sessionRepository.findIdsByUserAndStatus(student, ChatbotSessionStatus.ACTIVE)).thenReturn(listOf(5L))
        `when`(sessionRepository.findAllByIdInForUpdate(listOf(5L))).thenReturn(listOf(previous))
        `when`(sessionRepository.save(anyOf(ChatbotSession::class.java))).thenAnswer { ChatbotSession(id = 11L, user = student) }

        service().createSession(student)

        val order = inOrder(sessionRepository, userRepository)
        order.verify(sessionRepository).findAllByIdInForUpdate(listOf(5L))
        order.verify(userRepository).findByIdForUpdate(1L)
        order.verify(sessionRepository).findFirstByUserAndStatusOrderByIdDesc(student, ChatbotSessionStatus.ACTIVE)
    }

    @Test
    fun `잠근 계정이 탈퇴했으면 상담을 만들지 않는다`() {
        val withdrawn = User(id = 1L, email = "kim2301@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        withdrawn.withdraw(LocalDateTime.now())
        `when`(userRepository.findByIdForUpdate(1L)).thenReturn(withdrawn)

        assertFailsWith<AccessDeniedException> { service().createSession(student) }
        verify(sessionRepository, never()).save(anyOf(ChatbotSession::class.java))
    }

    @Test
    fun `진행 중인 상담이 없으면 session이 null이다`() {
        assertNull(service().getActiveSession(student).session)
    }

    @Test
    fun `상담 메시지는 남의 상담이면 조회할 수 없다`() {
        assertFailsWith<AccessDeniedException> { service().getMessages(other, 10L) }
    }
}
