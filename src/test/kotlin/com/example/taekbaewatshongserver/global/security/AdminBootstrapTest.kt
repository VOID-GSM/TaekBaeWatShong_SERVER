package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdminBootstrapTest {

    @Test
    fun `설정값과 입력값 모두 대소문자와 앞뒤 공백을 무시하고 비교한다`() {
        val bootstrap = AdminBootstrap(" TeamVoid0107@Gmail.com ")

        assertTrue(bootstrap.isBootstrapEmail("teamvoid0107@gmail.com"))
        assertTrue(bootstrap.isBootstrapEmail("  TEAMVOID0107@GMAIL.COM "))
        assertFalse(bootstrap.isBootstrapEmail("other@gmail.com"))
    }

    @Test
    fun `설정값이 비어 있으면 어떤 이메일도 부트스트랩으로 보지 않는다`() {
        val bootstrap = AdminBootstrap("  ")

        assertFalse(bootstrap.isBootstrapEmail(""))
        assertFalse(bootstrap.isBootstrapEmail("  "))
    }

    @Test
    fun `부트스트랩 이메일을 쓰는 STAFF 관리자만 VOID 계정이다`() {
        val bootstrap = AdminBootstrap(VOID_EMAIL)

        assertTrue(bootstrap.isVoidTeam(user(VOID_EMAIL, Role.ADMIN, AdminType.STAFF)))
        assertFalse(bootstrap.isVoidTeam(user("teacher@gsm.hs.kr", Role.ADMIN, AdminType.STAFF)))
        assertFalse(bootstrap.isVoidTeam(user(VOID_EMAIL, Role.ADMIN, AdminType.DRIVER)))
        assertFalse(bootstrap.isVoidTeam(user(VOID_EMAIL, Role.STUDENT)))
    }

    private fun user(email: String, role: Role, adminType: AdminType? = null) = User(
        email = email,
        name = "사용자",
        provider = AuthProvider.GOOGLE,
        role = role,
        adminType = adminType,
    )

    private companion object {
        const val VOID_EMAIL = "teamvoid0107@gmail.com"
    }
}
