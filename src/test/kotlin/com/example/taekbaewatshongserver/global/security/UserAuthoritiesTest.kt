package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class UserAuthoritiesTest {

    private fun authoritiesOf(role: Role, adminType: AdminType? = null): List<String> = UserAuthorities.of(
        User(id = 1L, email = "user@gsm.hs.kr", name = "사용자", provider = AuthProvider.GOOGLE, role = role, adminType = adminType),
        AdminBootstrap("teamvoid@gsm.hs.kr"),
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
}
