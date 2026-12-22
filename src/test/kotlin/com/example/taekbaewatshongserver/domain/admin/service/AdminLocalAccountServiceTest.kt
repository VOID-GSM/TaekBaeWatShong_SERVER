package com.example.taekbaewatshongserver.domain.admin.service

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.exception.UserException
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.time.LocalDateTime
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AdminLocalAccountServiceTest {

    private val staff = User(id = 1L, email = "staff@gsm.hs.kr", name = "학생부", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)

    // Kotlin의 non-null 파라미터와 Mockito 매처(any())가 충돌하지 않도록, 매처 대신 기본 Answer로 동작을 정한다.
    private val users = mutableMapOf<Long, User>()
    private val lookups = mutableListOf<Pair<String, AuthProvider>>()
    private val userRepository: UserRepository = mock(UserRepository::class.java) { invocation ->
        when (invocation.method.name) {
            "findById" -> Optional.ofNullable(users[invocation.getArgument<Long>(0)])
            "findByEmailAndProviderAndWithdrawnAtIsNull" -> {
                val email = invocation.getArgument<String>(0)
                val provider = invocation.getArgument<AuthProvider>(1)
                lookups += email to provider
                users.values.firstOrNull { it.email == email && it.provider == provider && !it.isWithdrawn }
            }
            else -> null
        }
    }

    private val withdrawn = mutableListOf<User>()
    private var withdrawalFailure: RuntimeException? = null
    private val userWithdrawalService: UserWithdrawalService = mock(UserWithdrawalService::class.java) { invocation ->
        if (invocation.method.name == "withdraw") {
            withdrawalFailure?.let { throw it }
            withdrawn += invocation.getArgument<User>(0)
        }
        null
    }

    private val service = AdminLocalAccountService(userRepository, userWithdrawalService)

    private fun givenUser(id: Long, provider: AuthProvider, role: Role = Role.STUDENT, adminType: AdminType? = null): User {
        val user = User(id = id, email = "u$id@gsm.hs.kr", name = "사용자$id", provider = provider, role = role, adminType = adminType)
        users[id] = user
        return user
    }

    @Test
    fun `이메일 앞뒤 공백을 잘라 LOCAL 계정만 정확히 일치로 찾는다`() {
        givenUser(10L, AuthProvider.LOCAL)

        val response = service.search("  u10@gsm.hs.kr ")

        assertEquals(listOf("u10@gsm.hs.kr" to AuthProvider.LOCAL), lookups)
        assertEquals(1, response.accounts.size)
        val account = response.accounts.single()
        assertEquals(10L, account.userId)
        assertEquals("u10@gsm.hs.kr", account.email)
        assertEquals("사용자10", account.name)
        assertEquals(Role.STUDENT, account.role)
    }

    @Test
    fun `소셜 계정이나 없는 이메일은 빈 목록이다`() {
        givenUser(10L, AuthProvider.GOOGLE)

        assertTrue(service.search("u10@gsm.hs.kr").accounts.isEmpty())
        assertTrue(service.search("none@gsm.hs.kr").accounts.isEmpty())
    }

    @Test
    fun `LOCAL 학생·선생님 계정은 회원 탈퇴 경로로 비활성화된다`() {
        val student = givenUser(10L, AuthProvider.LOCAL)
        val teacher = givenUser(11L, AuthProvider.LOCAL, Role.TEACHER)

        service.deactivate(staff, 10L)
        service.deactivate(staff, 11L)

        assertEquals(listOf(student, teacher), withdrawn)
    }

    @Test
    fun `소셜 계정은 404이고 탈퇴 처리하지 않는다`() {
        listOf(AuthProvider.GOOGLE, AuthProvider.DATAGSM, AuthProvider.APPLE).forEachIndexed { i, provider ->
            givenUser(20L + i, provider)

            val exception = assertFailsWith<UserException.NotFound> { service.deactivate(staff, 20L + i) }
            assertEquals("이메일 가입 계정을 찾을 수 없습니다.", exception.message)
        }
        assertTrue(withdrawn.isEmpty())
    }

    @Test
    fun `이미 탈퇴했거나 없는 계정은 404다`() {
        givenUser(10L, AuthProvider.LOCAL).withdrawnAt = LocalDateTime.now()

        assertFailsWith<UserException.NotFound> { service.deactivate(staff, 10L) }
        assertFailsWith<UserException.NotFound> { service.deactivate(staff, 99L) }
        assertTrue(withdrawn.isEmpty())
    }

    @Test
    fun `LOCAL 관리자 계정은 유형과 관계없이 409로 거부된다`() {
        listOf(AdminType.STAFF, AdminType.DRIVER, AdminType.KIOSK, null).forEachIndexed { i, adminType ->
            givenUser(30L + i, AuthProvider.LOCAL, Role.ADMIN, adminType)

            assertFailsWith<UserException.AdminDeactivation> { service.deactivate(staff, 30L + i) }
        }
        assertTrue(withdrawn.isEmpty())
    }

    @Test
    fun `자기 자신은 409로 거부된다`() {
        users[1L] = staff

        assertFailsWith<UserException.SelfDeactivation> { service.deactivate(staff, 1L) }
        assertTrue(withdrawn.isEmpty())
    }

    @Test
    fun `도착한 택배가 있어 탈퇴가 막히면 관리자용 문구의 409로 바꿔 던진다`() {
        givenUser(10L, AuthProvider.LOCAL)
        withdrawalFailure = UserException.HasArrivedParcel()

        val exception = assertFailsWith<UserException.HasArrivedParcel> { service.deactivate(staff, 10L) }

        assertEquals(AdminLocalAccountService.HAS_ARRIVED_PARCEL_MESSAGE, exception.message)
    }
}
