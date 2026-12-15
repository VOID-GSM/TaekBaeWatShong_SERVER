package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatRoomResponseTest {

    private val student = User(id = 1L, email = "s@gsm.hs.kr", name = "학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT, studentNumber = "2101")
    private val council = User(id = 2L, email = "c@gsm.hs.kr", name = "학생회", provider = AuthProvider.DATAGSM, role = Role.STUDENT, studentNumber = "3101", studentCouncil = true)

    @Test
    fun `학생회 상담방에서는 양쪽 모두 상대 학번을 null로 준다`() {
        val room = ChatRoom.of(ChatRoomType.COUNCIL, student, council)

        val byStudent = ChatRoomResponse.of(room, student)
        val byCouncil = ChatRoomResponse.of(room, council)

        assertEquals(2L, byStudent.partner.id)
        assertEquals("학생회", byStudent.partner.name)
        assertNull(byStudent.partner.studentNumber)
        assertEquals(1L, byCouncil.partner.id)
        assertNull(byCouncil.partner.studentNumber)
    }

    @Test
    fun `학생생활안전부 방에서는 지금처럼 상대 학번을 준다`() {
        val staff = User(id = 3L, email = "t@gsm.hs.kr", name = "선생님", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF)
        val room = ChatRoom.of(ChatRoomType.STAFF, student, staff)

        val byStaff = ChatRoomResponse.of(room, staff)

        assertEquals("2101", byStaff.partner.studentNumber)
        // VOID 계정도 STAFF 관리자라 별도 값으로만 구분된다.
        assertEquals(false, ChatRoomResponse.of(room, student).partner.voidTeam)
        assertEquals(true, ChatRoomResponse.of(room, student, partnerIsVoidTeam = true).partner.voidTeam)
    }

    @Test
    fun `학생회 학생이 관리자가 된 방에서는 일반 방처럼 학번을 준다`() {
        val promoted = User(id = 2L, email = "c@gsm.hs.kr", name = "학생회", provider = AuthProvider.DATAGSM, role = Role.STUDENT, studentCouncil = true)
        val room = ChatRoom.of(ChatRoomType.COUNCIL, student, promoted)
        promoted.promoteToAdmin(AdminType.STAFF)

        assertEquals("2101", ChatRoomResponse.of(room, promoted).partner.studentNumber)
    }
}
