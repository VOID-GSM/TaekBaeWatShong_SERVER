package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserServiceTest {

    private val service = UserService(AdminBootstrap(VOID_EMAIL))

    private fun user(
        email: String = VOID_EMAIL,
        provider: AuthProvider = AuthProvider.GOOGLE,
        role: Role = Role.ADMIN,
        adminType: AdminType? = AdminType.STAFF,
    ) = User(id = 1L, email = email, name = "VOID", provider = provider, role = role, adminType = adminType)

    @Test
    fun `VOID 팀 소셜 계정은 voidTeam과 초대 코드 발급 가능이 모두 true다`() {
        val response = service.getMe(user(email = " TeamVoid0107@gmail.com "))

        assertTrue(response.voidTeam)
        assertTrue(response.canIssueAdminInviteCode)
        assertEquals("STAFF", response.adminType)
    }

    @Test
    fun `같은 이메일로 이메일 가입한 계정은 VOID 팀으로 보이지만 초대 코드는 발급할 수 없다`() {
        val response = service.getMe(user(provider = AuthProvider.LOCAL))

        assertTrue(response.voidTeam)
        assertFalse(response.canIssueAdminInviteCode)
    }

    @Test
    fun `학생생활안전부 선생님·택배기사·키오스크·학생은 둘 다 false다`() {
        listOf(
            user(email = "teacher@gsm.hs.kr"),
            user(email = "driver@gsm.hs.kr", adminType = AdminType.DRIVER),
            user(email = "kiosk@gsm.hs.kr", adminType = AdminType.KIOSK),
            user(email = "s25000@gsm.hs.kr", role = Role.STUDENT, adminType = null),
        ).forEach {
            val response = service.getMe(it)
            assertFalse(response.voidTeam, "${it.email} ${it.role} ${it.adminType}")
            assertFalse(response.canIssueAdminInviteCode, "${it.email} ${it.role} ${it.adminType}")
        }
    }

    @Test
    fun `첫 관리자 이메일이어도 학생생활안전부가 아니면 VOID 팀은 아니고, 키오스크·학생이면 발급도 못 한다`() {
        val driver = service.getMe(user(adminType = AdminType.DRIVER))
        assertFalse(driver.voidTeam)
        assertTrue(driver.canIssueAdminInviteCode)

        listOf(user(adminType = AdminType.KIOSK), user(role = Role.STUDENT, adminType = null)).forEach {
            assertFalse(service.getMe(it).canIssueAdminInviteCode, "${it.role} ${it.adminType}")
        }
    }

    companion object {
        private const val VOID_EMAIL = "teamvoid0107@gmail.com"
    }
}
