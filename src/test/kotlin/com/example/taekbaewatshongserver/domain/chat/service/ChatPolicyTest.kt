package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatException
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatPolicyTest {

    private var sequence = 0L

    private fun user(role: Role, provider: AuthProvider = AuthProvider.DATAGSM, adminType: AdminType? = null): User = User(
        id = ++sequence,
        email = "user$sequence@gsm.hs.kr",
        name = "사용자$sequence",
        provider = provider,
        role = role,
        adminType = adminType,
    )

    private fun staff(): User = user(Role.ADMIN, AuthProvider.LOCAL, AdminType.STAFF)

    private fun driver(): User = user(Role.ADMIN, AuthProvider.LOCAL, AdminType.DRIVER)

    private fun unclassifiedAdmin(): User = user(Role.ADMIN, AuthProvider.LOCAL)

    @Test
    fun `학생생활안전부 관리자와 학생은 채팅할 수 있다`() {
        val staff = staff()
        val student = user(Role.STUDENT)

        assertEquals(ChatRoomType.STAFF, ChatPolicy.resolveRoomType(staff, student))
        assertEquals(ChatRoomType.STAFF, ChatPolicy.resolveRoomType(student, staff))
    }

    @Test
    fun `학생생활안전부 관리자와 선생님은 채팅할 수 있다`() {
        val staff = staff()
        val teacher = user(Role.TEACHER)

        assertEquals(ChatRoomType.STAFF, ChatPolicy.resolveRoomType(staff, teacher))
        assertEquals(ChatRoomType.STAFF, ChatPolicy.resolveRoomType(teacher, staff))
    }

    @Test
    fun `구글로 로그인한 학생도 학생생활안전부 관리자와는 채팅할 수 있다`() {
        val staff = staff()
        val student = user(Role.STUDENT, AuthProvider.GOOGLE)

        assertEquals(ChatRoomType.STAFF, ChatPolicy.resolveRoomType(student, staff))
    }

    @Test
    fun `택배기사와 유형이 정해지지 않은 관리자는 학생·선생님과 채팅할 수 없다`() {
        for (admin in listOf(driver(), unclassifiedAdmin())) {
            for (client in listOf(user(Role.STUDENT), user(Role.TEACHER, AuthProvider.GOOGLE))) {
                val exception = assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveRoomType(client, admin) }
                assertTrue(exception.message?.contains("학생생활안전부") == true)
                assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveRoomType(admin, client) }
                assertFalse(ChatPolicy.canAccessRoomWith(client, admin))
                assertFalse(ChatPolicy.canAccessRoomWith(admin, client))
            }
        }
    }

    @Test
    fun `DataGSM으로 로그인한 학생과 선생님은 채팅할 수 있다`() {
        val student = user(Role.STUDENT)
        val teacher = user(Role.TEACHER)

        assertEquals(ChatRoomType.CLIENT, ChatPolicy.resolveRoomType(student, teacher))
        assertEquals(ChatRoomType.CLIENT, ChatPolicy.resolveRoomType(teacher, student))
    }

    @Test
    fun `한쪽이라도 DataGSM 로그인이 아니면 학생과 선생님은 채팅할 수 없다`() {
        val googleStudent = user(Role.STUDENT, AuthProvider.GOOGLE)
        val teacher = user(Role.TEACHER)

        val exception = assertFailsWith<ChatException.NotAllowed> {
            ChatPolicy.resolveRoomType(googleStudent, teacher)
        }
        assertTrue(exception.message?.contains("DataGSM") == true)
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveRoomType(teacher, googleStudent) }
    }

    @Test
    fun `학생끼리는 채팅할 수 없다`() {
        assertFailsWith<ChatException.NotAllowed> {
            ChatPolicy.resolveRoomType(user(Role.STUDENT), user(Role.STUDENT))
        }
    }

    @Test
    fun `선생님끼리는 채팅할 수 없다`() {
        assertFailsWith<ChatException.NotAllowed> {
            ChatPolicy.resolveRoomType(user(Role.TEACHER), user(Role.TEACHER))
        }
    }

    @Test
    fun `관리자끼리는 채팅할 수 없다`() {
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveRoomType(staff(), staff()) }
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveRoomType(staff(), driver()) }
    }

    @Test
    fun `자기 자신과는 채팅할 수 없다`() {
        val student = user(Role.STUDENT)

        assertFailsWith<ChatException.SelfChat> { ChatPolicy.resolveRoomType(student, student) }
    }

    @Test
    fun `isAllowed는 예외 대신 허용 여부를 돌려준다`() {
        val student = user(Role.STUDENT)

        assertTrue(ChatPolicy.isAllowed(student, user(Role.TEACHER)))
        assertFalse(ChatPolicy.isAllowed(student, user(Role.STUDENT)))
    }

    @Test
    fun `채팅 상대 조회 조건은 본인 역할과 로그인 수단에 따라 달라진다`() {
        assertEquals(
            ChatPartnerCondition(roles = setOf(Role.STUDENT, Role.TEACHER)),
            ChatPolicy.partnerCondition(staff()),
        )
        assertTrue(ChatPolicy.partnerCondition(driver()).isEmpty)
        assertTrue(ChatPolicy.partnerCondition(unclassifiedAdmin()).isEmpty)
        assertEquals(
            ChatPartnerCondition(roles = setOf(Role.ADMIN), dataGsmOnlyRole = Role.TEACHER),
            ChatPolicy.partnerCondition(user(Role.STUDENT)),
        )
        assertEquals(
            ChatPartnerCondition(roles = setOf(Role.ADMIN)),
            ChatPolicy.partnerCondition(user(Role.TEACHER, AuthProvider.GOOGLE)),
        )
    }

    @Test
    fun `채팅 상대 조회 조건은 isAllowed와 같은 결과를 낸다`() {
        val adminTypes = AdminType.entries + listOf(null)
        val users = Role.entries.flatMap { role ->
            AuthProvider.entries.flatMap { provider ->
                if (role == Role.ADMIN) adminTypes.map { user(role, provider, it) } else listOf(user(role, provider))
            }
        }

        for (viewer in users) {
            val condition = ChatPolicy.partnerCondition(viewer)
            for (candidate in users.filter { it.id != viewer.id }) {
                assertEquals(
                    ChatPolicy.isAllowed(viewer, candidate),
                    condition.matches(candidate),
                    "${viewer.role}/${viewer.adminType}/${viewer.provider} -> ${candidate.role}/${candidate.adminType}/${candidate.provider}",
                )
            }
        }
    }

    @Test
    fun `탈퇴한 사용자와는 채팅할 수 없다`() {
        val staff = staff()
        val student = user(Role.STUDENT).apply { withdraw(LocalDateTime.of(2026, 12, 7, 12, 0)) }

        assertFailsWith<ChatException.PartnerWithdrawn> { ChatPolicy.resolveRoomType(staff, student) }
        assertFalse(ChatPolicy.isAllowed(staff, student))
    }

    @Test
    fun `탈퇴한 상대와의 기존 방은 계속 볼 수 있다`() {
        val staff = staff()
        val student = user(Role.STUDENT).apply { withdraw(LocalDateTime.of(2026, 12, 7, 12, 0)) }

        assertTrue(ChatPolicy.canAccessRoomWith(staff, student))
    }

    private fun council(): User = user(Role.STUDENT).apply { studentCouncil = true }

    private fun councilRoom(student: User, council: User): ChatRoom = ChatRoom.of(ChatRoomType.COUNCIL, student, council)

    @Test
    fun `학생회 방은 학생과 학생회 학생 사이에서만 만들 수 있다`() {
        val student = user(Role.STUDENT)
        val council = council()

        assertEquals(ChatRoomType.COUNCIL, ChatPolicy.resolveCouncilRoomType(student, council))
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveCouncilRoomType(student, user(Role.STUDENT)) }
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.resolveCouncilRoomType(user(Role.TEACHER), council) }
        assertFailsWith<ChatException.SelfChat> { ChatPolicy.resolveCouncilRoomType(council, council) }
        council.withdrawnAt = LocalDateTime.now()
        assertFailsWith<ChatException.PartnerWithdrawn> { ChatPolicy.resolveCouncilRoomType(student, council) }
    }

    @Test
    fun `학생회 학생도 일반 규칙으로는 학생과 채팅할 수 없고 상대 검색에도 안 나온다`() {
        val student = user(Role.STUDENT)
        val council = council()

        assertFalse(ChatPolicy.isAllowed(student, council))
        assertFalse(ChatPolicy.canAccessRoomWith(student, council))
        assertFalse(Role.STUDENT in ChatPolicy.partnerCondition(student).roles)
    }

    @Test
    fun `학생회 활동이 끝나도 방은 볼 수 있지만 둘 다 학생회가 아니면 보낼 수 없다`() {
        val student = user(Role.STUDENT)
        val council = council()
        val room = councilRoom(student, council)

        assertTrue(ChatPolicy.canAccessRoom(student, room))
        ChatPolicy.requireCanSend(student, room)
        ChatPolicy.requireCanSend(council, room)

        council.studentCouncil = false

        assertTrue(ChatPolicy.canAccessRoom(student, room))
        assertTrue(ChatPolicy.canAccessRoom(council, room))
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.requireCanSend(student, room) }
    }

    @Test
    fun `학생회 방 상대가 탈퇴하면 볼 수는 있지만 보낼 수 없다`() {
        val student = user(Role.STUDENT)
        val council = council()
        val room = councilRoom(student, council)
        council.withdrawnAt = LocalDateTime.now()

        assertTrue(ChatPolicy.canAccessRoom(student, room))
        assertFailsWith<ChatException.PartnerWithdrawn> { ChatPolicy.requireCanSend(student, room) }
    }

    @Test
    fun `학생회 방의 한쪽이 학생생활안전부 관리자가 되면 양쪽 모두 계속 보고 보낼 수 있다`() {
        val student = user(Role.STUDENT)
        val promoted = council()
        val room = councilRoom(student, promoted)
        promoted.promoteToAdmin(AdminType.STAFF)

        listOf(student, promoted).forEach {
            assertTrue(ChatPolicy.canAccessRoom(it, room))
            ChatPolicy.requireCanSend(it, room)
        }
    }

    @Test
    fun `학생회 방의 한쪽이 택배기사나 유형 미지정 관리자가 되거나 둘 다 관리자가 되면 볼 수도 보낼 수도 없다`() {
        listOf(AdminType.DRIVER, null).forEach { adminType ->
            val student = user(Role.STUDENT)
            val promoted = council()
            val room = councilRoom(student, promoted)
            promoted.promoteToAdmin(adminType)

            listOf(student, promoted).forEach {
                assertFalse(ChatPolicy.canAccessRoom(it, room))
                assertFailsWith<ChatException.NotAllowed> { ChatPolicy.requireCanSend(it, room) }
            }
        }

        val first = council()
        val second = council()
        val room = councilRoom(first, second)
        listOf(first, second).forEach { it.promoteToAdmin(AdminType.STAFF) }
        assertFalse(ChatPolicy.canAccessRoom(first, room))
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.requireCanSend(first, room) }
    }

    @Test
    fun `학생회 방이 아니면 기존 쌍 규칙으로 열람과 전송을 판단한다`() {
        val staff = staff()
        val student = user(Role.STUDENT)
        val staffRoom = ChatRoom.of(ChatRoomType.STAFF, staff, student)

        assertTrue(ChatPolicy.canAccessRoom(student, staffRoom))
        ChatPolicy.requireCanSend(student, staffRoom)

        staff.adminType = AdminType.DRIVER
        assertFalse(ChatPolicy.canAccessRoom(student, staffRoom))
        assertFailsWith<ChatException.NotAllowed> { ChatPolicy.requireCanSend(student, staffRoom) }
    }

    @Test
    fun `학생과 선생님 채팅 상대는 차단할 수 있지만 관리자가 낀 조합은 차단할 수 없다`() {
        val student = user(Role.STUDENT)
        val teacher = user(Role.TEACHER)

        assertTrue(ChatPolicy.isBlockable(student, teacher, sharedRoom = null))
        assertTrue(ChatPolicy.isBlockable(teacher, student, sharedRoom = null))
        listOf(staff(), driver(), unclassifiedAdmin()).forEach { admin ->
            assertFalse(ChatPolicy.isBlockable(student, admin, sharedRoom = null))
            assertFalse(ChatPolicy.isBlockable(admin, student, sharedRoom = null))
        }
        assertFalse(ChatPolicy.isBlockable(user(Role.STUDENT, AuthProvider.GOOGLE), teacher, sharedRoom = null))
    }

    @Test
    fun `학생회 상담방을 함께 쓰는 학생끼리는 양쪽 모두 차단할 수 있다`() {
        val student = user(Role.STUDENT)
        val council = council()
        val room = councilRoom(student, council)

        assertTrue(ChatPolicy.isBlockable(student, council, room))
        assertTrue(ChatPolicy.isBlockable(council, student, room))

        // 학생회 활동이 끝나도 학생회 규칙이 적용되는 방이 남아 있으면 차단할 수 있다.
        council.studentCouncil = false
        assertTrue(ChatPolicy.isBlockable(student, council, room))
        assertTrue(ChatPolicy.isBlockable(council, student, room))
    }

    @Test
    fun `방이 없어도 학생과 지금 학생회인 학생은 서로 차단할 수 있다`() {
        val student = user(Role.STUDENT, AuthProvider.GOOGLE)
        val council = council()

        assertTrue(ChatPolicy.isBlockable(student, council, sharedRoom = null))
        assertTrue(ChatPolicy.isBlockable(council, student, sharedRoom = null))
    }

    @Test
    fun `학생회와 관계없는 학생끼리, 자기 자신, 탈퇴한 사용자는 차단할 수 없다`() {
        val first = user(Role.STUDENT)
        val second = user(Role.STUDENT)
        val council = council()

        assertFalse(ChatPolicy.isBlockable(first, second, sharedRoom = null))
        assertFalse(ChatPolicy.isBlockable(council, council, sharedRoom = null))

        council.withdrawnAt = LocalDateTime.now()
        assertFalse(ChatPolicy.isBlockable(first, council, sharedRoom = null))
    }

    @Test
    fun `학생회 규칙이 적용되지 않는 학생회 방으로는 차단할 수 없다`() {
        val student = user(Role.STUDENT)
        val promoted = council()
        val room = councilRoom(student, promoted)
        promoted.promoteToAdmin(AdminType.STAFF)

        assertFalse(ChatPolicy.isBlockable(student, promoted, room))
        assertFalse(ChatPolicy.isBlockable(promoted, student, room))
    }
}
