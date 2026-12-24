package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomCreateResult
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomResponse
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.service.ChatContentFilter
import com.example.taekbaewatshongserver.domain.chat.service.ChatService
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotAssigneeResponse
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.core.io.DefaultResourceLoader
import org.springframework.security.access.AccessDeniedException
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatbotHandoffServiceTest {

    private val student = User(id = 1L, email = "s@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val googleStudent = User(id = 3L, email = "g@gmail.com", name = "이학생", provider = AuthProvider.GOOGLE, role = Role.STUDENT)
    private val staff = User(id = 2L, email = "t@gsm.hs.kr", name = "김선생", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)

    private val sessionRepository: ChatbotSessionRepository = mock(ChatbotSessionRepository::class.java)
    private val messageRepository: ChatbotMessageRepository = mock(ChatbotMessageRepository::class.java)
    private val assigneeSelector: ChatbotAssigneeSelector = mock(ChatbotAssigneeSelector::class.java)
    private val chatService: ChatService = mock(ChatService::class.java)
    private val chatContentFilter = ChatContentFilter(DefaultResourceLoader(), "classpath:chat/banned-words.txt")
    private val service = ChatbotHandoffService(sessionRepository, messageRepository, assigneeSelector, chatService, chatContentFilter)

    private val room = ChatRoom(id = 50L, type = ChatRoomType.STAFF, participantLow = student, participantHigh = staff)
    private val roomResponse = ChatRoomResponse.of(room, student)

    private fun session(owner: User = student) = ChatbotSession(id = 10L, user = owner).also {
        `when`(sessionRepository.findByIdForUpdate(10L)).thenReturn(it)
    }

    private fun stubSuccess(owner: User = student) {
        `when`(assigneeSelector.select(eqOf(owner), eqOf(ChatbotHandoffTarget.STUDENT_AFFAIRS), anyOf(LocalDateTime::class.java))).thenReturn(staff)
        `when`(chatService.createOrGetHandoffRoom(owner, staff, ChatRoomType.STAFF)).thenReturn(ChatRoomCreateResult(roomResponse, created = true))
    }

    private fun handoff(summary: String? = null, target: ChatbotHandoffTarget = ChatbotHandoffTarget.STUDENT_AFFAIRS, user: User = student) = service.handoff(user, 10L, ChatbotHandoffRequest(target = target, summary = summary))

    private fun verifySentSummary(expected: String) {
        verify(chatService).sendMessage(student, 50L, ChatMessageSendRequest("[챗봇 상담 요약]\n$expected"))
    }

    @Test
    fun `연결하면 상담 요약을 학생 명의로 보내고 세션을 HANDED_OFF로 바꾼다`() {
        val session = session()
        stubSuccess()

        val response = handoff(summary = "  택배가 보관 구역에 없어요  ")

        verifySentSummary("택배가 보관 구역에 없어요")
        assertFalse(response.alreadyHandedOff)
        assertEquals(50L, response.room.id)
        assertEquals(ChatbotSessionStatus.HANDED_OFF, response.session.status)
        assertEquals(ChatbotHandoffTarget.STUDENT_AFFAIRS, response.session.handoffTarget)
        assertEquals(50L, response.session.chatRoomId)
        assertFalse(response.session.handoffAvailable)
        assertEquals(staff, session.assignee)
        assertTrue(session.handedOffAt != null)
    }

    @Test
    fun `담당자를 고르면 그 담당자와 연결한다`() {
        val session = session()
        `when`(assigneeSelector.choose(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, 2L)).thenReturn(staff)
        `when`(chatService.createOrGetHandoffRoom(student, staff, ChatRoomType.STAFF)).thenReturn(ChatRoomCreateResult(roomResponse, created = true))

        service.handoff(student, 10L, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, "요약", assigneeId = 2L))

        assertEquals(staff, session.assignee)
        verify(assigneeSelector).choose(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, 2L)
        verifyNoMoreInteractions(assigneeSelector)
    }

    @Test
    fun `담당자 목록은 ID와 이름만 주고, DataGSM 계정이 아니면 학생회를 볼 수 없다`() {
        `when`(assigneeSelector.availableAssignees(student, ChatbotHandoffTarget.STUDENT_AFFAIRS)).thenReturn(listOf(staff))

        assertEquals(
            listOf(ChatbotAssigneeResponse(id = 2L, name = "김선생")),
            service.getAssignees(student, ChatbotHandoffTarget.STUDENT_AFFAIRS).assignees,
        )
        assertFailsWith<ChatbotException.CouncilHandoffNotAllowed> {
            service.getAssignees(googleStudent, ChatbotHandoffTarget.STUDENT_COUNCIL)
        }
    }

    @Test
    fun `같은 대상으로 다시 부르면 새로 보내지 않고 기존 방을 돌려준다`() {
        session().handOff(ChatbotHandoffTarget.STUDENT_AFFAIRS, staff, 50L, LocalDateTime.now())
        `when`(chatService.getRoom(student, 50L)).thenReturn(roomResponse)

        val response = handoff()

        assertTrue(response.alreadyHandedOff)
        assertEquals(50L, response.room.id)
        verifyNoInteractions(assigneeSelector)
        verify(chatService).getRoom(student, 50L)
        verifyNoMoreInteractions(chatService)
    }

    @Test
    fun `이미 연결된 상담을 다른 대상으로 연결하면 AlreadyHandedOff다`() {
        session().handOff(ChatbotHandoffTarget.STUDENT_AFFAIRS, staff, 50L, LocalDateTime.now())

        val exception = assertFailsWith<ChatbotException.AlreadyHandedOff> { handoff(target = ChatbotHandoffTarget.STUDENT_COUNCIL) }

        assertEquals("이미 학생부 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요.", exception.message)
        verifyNoInteractions(chatService)
    }

    @Test
    fun `이미 연결된 상담에 같은 담당자를 고르면 기존 방을 주고, 다른 담당자를 고르면 AlreadyHandedOff다`() {
        session().handOff(ChatbotHandoffTarget.STUDENT_AFFAIRS, staff, 50L, LocalDateTime.now())
        `when`(chatService.getRoom(student, 50L)).thenReturn(roomResponse)

        val response = service.handoff(student, 10L, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, assigneeId = 2L))

        assertTrue(response.alreadyHandedOff)
        assertEquals(50L, response.room.id)
        assertFailsWith<ChatbotException.AlreadyHandedOff> {
            service.handoff(student, 10L, ChatbotHandoffRequest(ChatbotHandoffTarget.STUDENT_AFFAIRS, assigneeId = 99L))
        }
        verifyNoInteractions(assigneeSelector)
        verify(chatService).getRoom(student, 50L)
        verifyNoMoreInteractions(chatService)
    }

    @Test
    fun `닫힌 상담은 연결할 수 없다`() {
        session().close(LocalDateTime.now())

        assertFailsWith<ChatbotException.SessionNotActive> { handoff() }
        verifyNoInteractions(assigneeSelector, chatService)
    }

    @Test
    fun `남의 상담은 연결할 수 없다`() {
        session(owner = googleStudent)

        assertFailsWith<AccessDeniedException> { handoff() }
        verifyNoInteractions(assigneeSelector, chatService)
    }

    @Test
    fun `없는 상담은 SessionNotFound다`() {
        assertFailsWith<ChatbotException.SessionNotFound> { handoff() }
    }

    @Test
    fun `DataGSM 계정이 아닌 학생은 학생회에 연결할 수 없다`() {
        val session = session(owner = googleStudent)

        assertFailsWith<ChatbotException.CouncilHandoffNotAllowed> { handoff(target = ChatbotHandoffTarget.STUDENT_COUNCIL, user = googleStudent) }
        assertEquals(ChatbotSessionStatus.ACTIVE, session.status)
        verifyNoInteractions(assigneeSelector, chatService)
    }

    @Test
    fun `연결할 사람이 없으면 세션은 ACTIVE로 남는다`() {
        val session = session()
        `when`(assigneeSelector.select(eqOf(student), eqOf(ChatbotHandoffTarget.STUDENT_AFFAIRS), anyOf(LocalDateTime::class.java)))
            .thenThrow(ChatbotException.NoAssignee())

        assertFailsWith<ChatbotException.NoAssignee> { handoff() }
        assertEquals(ChatbotSessionStatus.ACTIVE, session.status)
        verifyNoInteractions(chatService)
    }

    @Test
    fun `요약을 생략하면 챗봇이 마지막으로 쓴 요약을 보낸다`() {
        val session = session()
        stubSuccess()
        `when`(messageRepository.findFirstBySessionAndRoleAndHandoffSummaryIsNotNullOrderByIdDesc(session, ChatbotMessageRole.ASSISTANT)).thenReturn(
            ChatbotMessage.reply(
                session,
                "연결해 드릴게요.",
                llmCalled = true,
                handoffSuggested = true,
                handoffTarget = ChatbotHandoffTarget.STUDENT_AFFAIRS,
                handoffSummary = "챗봇 요약",
            ),
        )

        handoff(summary = "   ")

        verifySentSummary("챗봇 요약")
    }

    @Test
    fun `챗봇 요약도 없으면 최근 질문 3개를 시간순으로 보낸다`() {
        val session = session()
        stubSuccess()
        `when`(messageRepository.findTop3BySessionAndRoleOrderByIdDesc(session, ChatbotMessageRole.USER)).thenReturn(
            listOf("셋째", "둘째", "첫째").map { ChatbotMessage.question(session, it) },
        )

        handoff()

        verifySentSummary("- 첫째\n- 둘째\n- 셋째")
    }

    @Test
    fun `대화가 없으면 고정 문구를 보낸다`() {
        session()
        stubSuccess()

        handoff()

        verifySentSummary("챗봇 상담 없이 담당자 연결을 요청했습니다.")
    }

    @Test
    fun `요약은 900자로 잘라 채팅 메시지 1000자 제한을 넘지 않는다`() {
        session()
        stubSuccess()

        handoff(summary = "가".repeat(950))

        verifySentSummary("가".repeat(900))
    }

    @Test
    fun `요약의 금칙어는 연계를 막지 않고 가려서 보낸다`() {
        val session = session()
        stubSuccess()
        `when`(messageRepository.findTop3BySessionAndRoleOrderByIdDesc(session, ChatbotMessageRole.USER)).thenReturn(
            listOf(ChatbotMessage.question(session, "시 발 택배 언제 와요")),
        )

        val response = handoff()

        verifySentSummary("- * * 택배 언제 와요")
        assertEquals(ChatbotSessionStatus.HANDED_OFF, response.session.status)
    }
}
