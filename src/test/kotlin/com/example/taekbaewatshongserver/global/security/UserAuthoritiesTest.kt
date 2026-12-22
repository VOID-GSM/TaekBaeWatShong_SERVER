package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class UserAuthoritiesTest {

    private val adminBootstrap = AdminBootstrap(VOID_EMAIL)

    private fun authoritiesOf(
        role: Role,
        adminType: AdminType? = null,
        email: String = "user@gsm.hs.kr",
        provider: AuthProvider = AuthProvider.GOOGLE,
    ): List<String> = UserAuthorities.of(
        User(id = 1L, email = email, name = "사용자", provider = provider, role = role, adminType = adminType),
        adminBootstrap,
    ).map { it.authority }

    @Test
    fun `학생생활안전부 관리자만 ADMIN_STAFF 권한을 받는다`() {
        assertEquals(listOf("ROLE_ADMIN", "ADMIN_STAFF"), authoritiesOf(Role.ADMIN, AdminType.STAFF))
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN, AdminType.DRIVER))
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN))
        assertEquals(listOf("ROLE_TEACHER"), authoritiesOf(Role.TEACHER))
    }

    @Test
    fun `키오스크 계정은 ROLE_ADMIN 없이 ADMIN_KIOSK 권한만 받는다`() {
        assertEquals(listOf("ADMIN_KIOSK"), authoritiesOf(Role.ADMIN, AdminType.KIOSK))
    }

    @Test
    fun `VOID 팀 계정은 STAFF여도 ADMIN_STAFF 없이 ROLE_ADMIN만 받는다`() {
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN, AdminType.STAFF, email = VOID_EMAIL))
        // 부트스트랩 이메일 비교는 대소문자·공백을 무시한다(AdminBootstrap.isBootstrapEmail).
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN, AdminType.STAFF, email = " TeamVoid@GSM.hs.kr "))
        // isVoidTeam은 제공자를 보지 않으므로 같은 주소의 LOCAL STAFF 계정도 학생생활안전부 권한을 받지 않는다.
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN, AdminType.STAFF, email = VOID_EMAIL, provider = AuthProvider.LOCAL))
    }

    @Test
    fun `권한이 빠지는 것은 VOID 팀 계정뿐이고 다른 STAFF 관리자는 그대로 ADMIN_STAFF를 받는다`() {
        listOf("teacher@gsm.hs.kr", "council@gsm.hs.kr", "teamvoid@gsm.hs.kr.evil.com").forEach { email ->
            assertEquals(listOf("ROLE_ADMIN", "ADMIN_STAFF"), authoritiesOf(Role.ADMIN, AdminType.STAFF, email = email))
        }
    }

    @Test
    fun `부트스트랩 이메일이어도 STAFF 관리자가 아니면 원래 권한 그대로다`() {
        assertEquals(listOf("ADMIN_KIOSK"), authoritiesOf(Role.ADMIN, AdminType.KIOSK, email = VOID_EMAIL))
        assertEquals(listOf("ROLE_ADMIN"), authoritiesOf(Role.ADMIN, AdminType.DRIVER, email = VOID_EMAIL))
        assertEquals(listOf("ROLE_STUDENT"), authoritiesOf(Role.STUDENT, email = VOID_EMAIL))
    }

    @Test
    fun `부트스트랩 이메일이 비어 있으면 모든 STAFF 관리자가 ADMIN_STAFF를 받는다`() {
        val authorities = UserAuthorities.of(
            User(id = 1L, email = VOID_EMAIL, name = "사용자", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF),
            AdminBootstrap(""),
        ).map { it.authority }

        assertEquals(listOf("ROLE_ADMIN", "ADMIN_STAFF"), authorities)
    }

    companion object {
        private const val VOID_EMAIL = "teamvoid@gsm.hs.kr"
    }
}
