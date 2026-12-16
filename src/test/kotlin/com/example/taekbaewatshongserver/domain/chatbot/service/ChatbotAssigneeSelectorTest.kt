package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockState
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chat.service.ChatBlockService
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.repository.AssigneeHandoffCount
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyCollection
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChatbotAssigneeSelectorTest {

    private val student = councilStudent(1L)
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)

    private val userRepository: UserRepository = mock(UserRepository::class.java)
    private val chatRoomRepository: ChatRoomRepository = mock(ChatRoomRepository::class.java)
    private val sessionRepository: ChatbotSessionRepository = mock(ChatbotSessionRepository::class.java)
    private val chatBlockService: ChatBlockService = mock(ChatBlockService::class.java)
    private val selector = ChatbotAssigneeSelector(
        userRepository,
        chatRoomRepository,
        sessionRepository,
        chatBlockService,
        AdminBootstrap(VOID_EMAIL),
        ChatbotProperties(),
    )

    private fun staff(id: Long, email: String = "staff$id@gsm.hs.kr") = User(
        id = id,
        email = email,
        name = "선생님$id",
        provider = AuthProvider.LOCAL,
        role = Role.ADMIN,
        adminType = AdminType.STAFF,
    )

    private fun councilStudent(id: Long) = User(
        id = id,
        email = "student$id@gsm.hs.kr",
        name = "학생$id",
        provider = AuthProvider.DATAGSM,
        role = Role.STUDENT,
        studentCouncil = true,
    )

    private fun count(assigneeId: Long, handoffCount: Long) = object : AssigneeHandoffCount {
        override val assigneeId = assigneeId
        override val handoffCount = handoffCount
    }

    private fun stubStaff(vararg staff: User) {
        `when`(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)).thenReturn(staff.toList())
    }

    private fun stubCounts(vararg counts: AssigneeHandoffCount) {
        `when`(sessionRepository.countHandoffsByAssignee(anyCollection(), anyOf(LocalDateTime::class.java))).thenReturn(counts.toList())
    }

    private fun room(id: Long, type: ChatRoomType, partner: User, lastMessageAt: LocalDateTime?) = ChatRoom(
        id = id,
        type = type,
        participantLow = student,
        participantHigh = partner,
        lastMessageAt = lastMessageAt,
        createdAt = now.minusDays(10),
    )

    @Test
    fun `후보가 없으면 대상 이름이 들어간 NoAssignee다`() {
        stubStaff()

        val exception = assertFailsWith<ChatbotException.NoAssignee> { selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now) }

        assertEquals("지금 연결할 수 있는 학생부 담당자가 없습니다. 다른 연결 대상을 선택해주세요.", exception.message)
    }

    @Test
    fun `최근 연계가 가장 적은 담당자를 고르고 집계 기간은 30일이다`() {
        stubStaff(staff(5L), staff(6L), staff(7L))
        stubCounts(count(5L, 3), count(6L, 1), count(7L, 2))

        assertEquals(6L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
        verify(sessionRepository).countHandoffsByAssignee(listOf(5L, 6L, 7L), now.minusDays(30))
    }

    @Test
    fun `연계 수가 같으면 id가 작은 담당자를 고르고 기록이 없는 담당자는 0건이다`() {
        stubStaff(staff(5L), staff(6L), staff(7L))
        stubCounts(count(5L, 1))

        assertEquals(6L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
    }

    @Test
    fun `이미 방이 있는 담당자가 있으면 연계 수와 관계없이 가장 최근 방의 담당자를 고른다`() {
        stubStaff(staff(5L), staff(6L), staff(7L))
        stubCounts(count(6L, 10), count(7L, 20))
        `when`(chatRoomRepository.findAllByParticipant(student)).thenReturn(
            listOf(
                room(1L, ChatRoomType.STAFF, staff(6L), lastMessageAt = now.minusDays(3)),
                room(2L, ChatRoomType.STAFF, staff(7L), lastMessageAt = now.minusDays(1)),
            ),
        )

        assertEquals(7L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
    }

    @Test
    fun `후보가 아닌 상대나 다른 종류의 방은 재사용 대상이 아니다`() {
        stubStaff(staff(5L))
        `when`(chatRoomRepository.findAllByParticipant(student)).thenReturn(
            listOf(
                room(1L, ChatRoomType.STAFF, staff(99L), lastMessageAt = now),
                room(2L, ChatRoomType.CLIENT, staff(5L), lastMessageAt = now),
            ),
        )
        stubCounts()

        assertEquals(5L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
    }

    @Test
    fun `학생회 후보에서 본인과 차단 관계인 사람은 뺀다`() {
        val blocked = councilStudent(2L)
        val available = councilStudent(3L)
        `when`(userRepository.findAllByRoleAndStudentCouncilTrueAndWithdrawnAtIsNullOrderByIdAsc(Role.STUDENT))
            .thenReturn(listOf(student, blocked, available))
        `when`(chatBlockService.statesOf(student)).thenReturn(mapOf(2L to ChatBlockState(blockedByMe = true, blockedByPartner = false)))
        stubCounts()

        assertEquals(3L, selector.select(student, ChatbotHandoffTarget.STUDENT_COUNCIL, now).id)
    }

    @Test
    fun `학생이 고른 담당자는 연계 수와 관계없이 그대로 고르고, 후보가 아니면 NoAssignee다`() {
        val blocked = councilStudent(2L)
        `when`(userRepository.findAllByRoleAndStudentCouncilTrueAndWithdrawnAtIsNullOrderByIdAsc(Role.STUDENT))
            .thenReturn(listOf(student, blocked, councilStudent(3L), councilStudent(4L)))
        `when`(chatBlockService.statesOf(student)).thenReturn(mapOf(2L to ChatBlockState(blockedByMe = true, blockedByPartner = false)))

        assertEquals(listOf(3L, 4L), selector.availableAssignees(student, ChatbotHandoffTarget.STUDENT_COUNCIL).map { it.id })
        assertEquals(4L, selector.choose(student, ChatbotHandoffTarget.STUDENT_COUNCIL, 4L).id)
        // 본인, 차단 관계, 학생회가 아닌 사용자는 ID를 직접 보내도 고를 수 없다.
        listOf(1L, 2L, 99L).forEach {
            assertFailsWith<ChatbotException.NoAssignee> { selector.choose(student, ChatbotHandoffTarget.STUDENT_COUNCIL, it) }
        }
    }

    @Test
    fun `학생회 후보가 본인뿐이면 NoAssignee다`() {
        `when`(userRepository.findAllByRoleAndStudentCouncilTrueAndWithdrawnAtIsNullOrderByIdAsc(Role.STUDENT)).thenReturn(listOf(student))

        assertFailsWith<ChatbotException.NoAssignee> { selector.select(student, ChatbotHandoffTarget.STUDENT_COUNCIL, now) }
    }

    @Test
    fun `VOID 문의는 팀 계정으로만 가고 학생부 문의는 팀 계정으로 가지 않는다`() {
        stubStaff(staff(2L, VOID_EMAIL), staff(5L))
        stubCounts(count(5L, 10))

        assertEquals(2L, selector.select(student, ChatbotHandoffTarget.VOID_TEAM, now).id)
        assertEquals(5L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
    }

    @Test
    fun `팀 계정과 이미 방이 있어도 학생부 문의는 선생님에게 간다`() {
        val void = staff(2L, VOID_EMAIL)
        stubStaff(void, staff(5L))
        stubCounts()
        `when`(chatRoomRepository.findAllByParticipant(student)).thenReturn(listOf(room(1L, ChatRoomType.STAFF, void, lastMessageAt = now)))

        assertEquals(5L, selector.select(student, ChatbotHandoffTarget.STUDENT_AFFAIRS, now).id)
    }

    @Test
    fun `팀 계정이 없으면 VOID 문의는 NoAssignee다`() {
        stubStaff(staff(5L))

        val exception = assertFailsWith<ChatbotException.NoAssignee> { selector.select(student, ChatbotHandoffTarget.VOID_TEAM, now) }

        assertEquals("지금 연결할 수 있는 VOID 담당자가 없습니다. 다른 연결 대상을 선택해주세요.", exception.message)
    }

    private companion object {
        const val VOID_EMAIL = "teamvoid0107@gmail.com"
    }
}
