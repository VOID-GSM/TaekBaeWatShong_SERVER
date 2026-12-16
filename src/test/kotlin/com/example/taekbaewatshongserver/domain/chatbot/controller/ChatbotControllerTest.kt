package com.example.taekbaewatshongserver.domain.chatbot.controller

import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatPartnerResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomResponse
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotMessageSendRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.*
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotHandoffService
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.SerializationFeature
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.RequestMapping
import java.time.LocalDateTime
import kotlin.test.assertEquals

// 필터 체인(토큰 없음 302, 역할 거부 403)의 동작은 SecurityConfigTest에서 본다. 여기서는 상태 코드·검증 문구·응답 필드 이름과 권한 선언만 확인한다.
class ChatbotControllerTest {

    private val chatbotService: ChatbotService = mock(ChatbotService::class.java)
    private val chatbotHandoffService: ChatbotHandoffService = mock(ChatbotHandoffService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ChatbotController(chatbotService, chatbotHandoffService))
        .setControllerAdvice(GlobalExceptionHandler())
        .setCustomArgumentResolvers(AuthenticationPrincipalArgumentResolver())
        // 실제 서버(Spring Boot 기본값)처럼 날짜를 배열이 아닌 문자열로 내려주게 맞춘다.
        .setMessageConverters(
            MappingJackson2HttpMessageConverter(
                Jackson2ObjectMapperBuilder.json().featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build(),
            ),
        )
        .build()

    private val student = User(id = 1L, email = "s@gsm.hs.kr", name = "학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT, studentNumber = "2101")
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0, 0)
    private val activeSession = ChatbotSessionResponse(
        id = 1L,
        status = ChatbotSessionStatus.ACTIVE,
        handoffAvailable = true,
        createdAt = now,
    )

    @BeforeEach
    fun setUp() {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(student, null, listOf(SimpleGrantedAuthority("ROLE_STUDENT")))
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `모든 엔드포인트에 학생 전용 권한이 붙어 있다`() {
        val endpoints = ChatbotController::class.java.declaredMethods
            .filter { AnnotatedElementUtils.hasAnnotation(it, RequestMapping::class.java) }

        assertEquals(6, endpoints.size)
        endpoints.forEach {
            assertEquals("hasRole('STUDENT')", it.getAnnotation(PreAuthorize::class.java)?.value, it.name)
        }
    }

    @Test
    fun `새 상담 시작은 201과 상담 정보를 준다`() {
        given(chatbotService.createSession(student)).willReturn(activeSession)

        mockMvc.perform(post("/chatbot/sessions"))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.handoffAvailable").value(true))
            .andExpect(jsonPath("$.handoffTarget").value(nullValue()))
            .andExpect(jsonPath("$.chatRoomId").value(nullValue()))
            .andExpect(jsonPath("$.createdAt").value("2026-12-15T10:00:00"))
    }

    @Test
    fun `진행 중인 상담이 없으면 200과 session null을 준다`() {
        given(chatbotService.getActiveSession(student)).willReturn(ChatbotActiveSessionResponse(session = null))

        mockMvc.perform(get("/chatbot/sessions/active"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.session").value(nullValue()))
    }

    @Test
    fun `상담 ID가 숫자가 아니면 400이다`() {
        mockMvc.perform(get("/chatbot/sessions/abc/messages"))
            .andExpect(status().isBadRequest)

        verifyNoInteractions(chatbotService)
    }

    @Test
    fun `메시지 조회는 200과 session·messages를 준다`() {
        given(chatbotService.getMessages(student, 1L)).willReturn(
            ChatbotMessageListResponse(
                session = activeSession,
                messages = listOf(
                    ChatbotMessageResponse(id = 10L, role = ChatbotMessageRole.USER, content = "택배 왔나요?", createdAt = now),
                ),
            ),
        )

        mockMvc.perform(get("/chatbot/sessions/1/messages"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.session.id").value(1))
            .andExpect(jsonPath("$.messages[0].role").value("USER"))
            .andExpect(jsonPath("$.messages[0].fallbackReason").value(nullValue()))
            .andExpect(jsonPath("$.messages[0].handoffSuggestion").value(nullValue()))
    }

    @Test
    fun `이전 질문에 답변하는 중이면 message 형식의 409다`() {
        given(chatbotService.sendMessage(student, 1L, ChatbotMessageSendRequest("질문"))).willThrow(ChatbotException.QuestionInProgress())

        mockMvc.perform(post("/chatbot/sessions/1/messages").contentType(MediaType.APPLICATION_JSON).content("""{"content":"질문"}"""))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.message").value("이전 질문에 답변하는 중입니다. 답변을 받은 뒤 다시 질문해주세요."))
    }

    @Test
    fun `질문이 공백만이면 message 형식의 400이다`() {
        mockMvc.perform(
            post("/chatbot/sessions/1/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"content": "   "}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("질문 내용을 입력해주세요."))

        verifyNoInteractions(chatbotService)
    }

    @Test
    fun `질문이 500자를 넘으면 message 형식의 400이다`() {
        mockMvc.perform(
            post("/chatbot/sessions/1/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"content": "${"가".repeat(501)}"}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("질문은 500자까지 입력할 수 있습니다."))

        verifyNoInteractions(chatbotService)
    }

    @Test
    fun `대체 답변도 201로 주고 연결 권유는 target·summary가 null인 객체다`() {
        val request = ChatbotMessageSendRequest(content = "택배 어디 있어요?")
        given(chatbotService.sendMessage(student, 1L, request)).willReturn(
            ChatbotReplyResponse(
                session = activeSession,
                userMessage = ChatbotMessageResponse(id = 10L, role = ChatbotMessageRole.USER, content = "택배 어디 있어요?", createdAt = now),
                reply = ChatbotMessageResponse(
                    id = 11L,
                    role = ChatbotMessageRole.ASSISTANT,
                    content = "지금은 답변이 어려워요. 담당자에게 연결할까요?",
                    fallbackReason = ChatbotFallbackReason.TIMEOUT,
                    handoffSuggestion = ChatbotMessageResponse.HandoffSuggestion(target = null, summary = null),
                    createdAt = now,
                ),
            ),
        )

        mockMvc.perform(
            post("/chatbot/sessions/1/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"content": "택배 어디 있어요?"}"""),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.userMessage.id").value(10))
            .andExpect(jsonPath("$.reply.role").value("ASSISTANT"))
            .andExpect(jsonPath("$.reply.fallbackReason").value("TIMEOUT"))
            .andExpect(jsonPath("$.reply.handoffSuggestion").exists())
            .andExpect(jsonPath("$.reply.handoffSuggestion.target").value(nullValue()))
            .andExpect(jsonPath("$.reply.handoffSuggestion.summary").value(nullValue()))
            .andExpect(jsonPath("$.session.handoffAvailable").value(true))
    }

    @Test
    fun `연결 대상이 모르는 값이면 400이다`() {
        mockMvc.perform(
            post("/chatbot/sessions/1/handoff")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"target": "PRINCIPAL"}"""),
        )
            .andExpect(status().isBadRequest)

        verifyNoInteractions(chatbotHandoffService)
    }

    @Test
    fun `연결 대상이 없으면 400이다`() {
        mockMvc.perform(
            post("/chatbot/sessions/1/handoff")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"summary": "요약"}"""),
        )
            .andExpect(status().isBadRequest)

        verifyNoInteractions(chatbotHandoffService)
    }

    @Test
    fun `상담 요약이 900자를 넘으면 message 형식의 400이다`() {
        mockMvc.perform(
            post("/chatbot/sessions/1/handoff")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"target": "STUDENT_AFFAIRS", "summary": "${"가".repeat(901)}"}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("상담 요약은 900자까지 입력할 수 있습니다."))

        verifyNoInteractions(chatbotHandoffService)
    }

    @Test
    fun `담당자 조회는 200과 담당자 목록을, 잘못된 대상은 400을 준다`() {
        given(chatbotHandoffService.getAssignees(student, ChatbotHandoffTarget.STUDENT_COUNCIL))
            .willReturn(ChatbotAssigneeListResponse(listOf(ChatbotAssigneeResponse(id = 12L, name = "김학생회"))))

        mockMvc.perform(get("/chatbot/handoff/assignees").param("target", "STUDENT_COUNCIL"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.assignees[0].id").value(12))
            .andExpect(jsonPath("$.assignees[0].name").value("김학생회"))
        mockMvc.perform(get("/chatbot/handoff/assignees").param("target", "NOBODY"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `담당자 연결은 200과 상담·채팅방을 준다`() {
        val request = ChatbotHandoffRequest(target = ChatbotHandoffTarget.STUDENT_AFFAIRS)
        given(chatbotHandoffService.handoff(student, 1L, request)).willReturn(
            ChatbotHandoffResponse(
                session = ChatbotSessionResponse(
                    id = 1L,
                    status = ChatbotSessionStatus.HANDED_OFF,
                    handoffAvailable = false,
                    handoffTarget = ChatbotHandoffTarget.STUDENT_AFFAIRS,
                    chatRoomId = 7L,
                    handedOffAt = now,
                    createdAt = now,
                ),
                room = ChatRoomResponse(
                    id = 7L,
                    type = ChatRoomType.STAFF,
                    partner = ChatPartnerResponse(id = 3L, name = "선생님", role = Role.ADMIN, adminType = AdminType.STAFF),
                    createdAt = now,
                ),
                alreadyHandedOff = false,
            ),
        )

        mockMvc.perform(
            post("/chatbot/sessions/1/handoff")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"target": "STUDENT_AFFAIRS"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.session.status").value("HANDED_OFF"))
            .andExpect(jsonPath("$.session.handoffAvailable").value(false))
            .andExpect(jsonPath("$.session.handoffTarget").value("STUDENT_AFFAIRS"))
            .andExpect(jsonPath("$.session.chatRoomId").value(7))
            .andExpect(jsonPath("$.room.id").value(7))
            .andExpect(jsonPath("$.alreadyHandedOff").value(false))
    }
}
