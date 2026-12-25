package com.example.taekbaewatshongserver.global.security.oauth

import com.example.taekbaewatshongserver.domain.admin.service.AdminInviteCodeService
import com.example.taekbaewatshongserver.domain.auth.service.AppleTokenService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.AdminInviteCodeException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import com.example.taekbaewatshongserver.global.security.UserPrincipal
import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.security.oauth2.core.OAuth2AccessToken
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.client.RestOperations
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.time.LocalDateTime
import java.util.Date
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CustomOAuth2UserServiceTest {

    // Kotlin의 non-null 파라미터와 Mockito 매처(any())가 충돌하지 않도록, 매처 대신 기본 Answer로 동작을 정한다.
    private val usersByEmail = mutableMapOf<String, User>()
    private val savedUsers = mutableListOf<User>()

    // usersByEmail에 없는 다른 관리자가 DB에 있다고 가정할 때 true로 둔다.
    private var otherAdminExists = false
    private val userRepository: UserRepository = mock(UserRepository::class.java) { invocation ->
        when (invocation.method.name) {
            // DB처럼 계정의 현재 이메일로 찾는다. 탈퇴로 이메일이 바뀐 계정은 원래 주소로 찾히지 않는다.
            "findByEmail" -> usersByEmail.values.firstOrNull { it.email == invocation.getArgument<String>(0) }
            "existsByRoleAndWithdrawnAtIsNull" -> {
                val role = invocation.getArgument<Role>(0)
                (role == Role.ADMIN && otherAdminExists) || usersByEmail.values.any { it.role == role }
            }
            "save" -> invocation.getArgument<User>(0).also { savedUsers += it }
            else -> null
        }
    }

    private val consumeCalls = mutableListOf<Pair<String, User>>()
    private var consumeFailure: AdminInviteCodeException? = null
    private val adminInviteCodeService: AdminInviteCodeService = mock(AdminInviteCodeService::class.java) { invocation ->
        when (invocation.method.name) {
            "consume" -> {
                val code = invocation.getArgument<String>(0)
                val user = invocation.getArgument<User>(1)
                consumeCalls += code to user
                consumeFailure?.let { throw it }
                user.role = Role.ADMIN
                user
            }
            else -> null
        }
    }

    private val appleKeyPair: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private var appleDecoderCreations = 0
    private val appleIdTokenVerifier = AppleIdTokenVerifier { clientId ->
        appleDecoderCreations++
        NimbusJwtDecoder.withPublicKey(appleKeyPair.public as RSAPublicKey).build().apply {
            setJwtValidator(AppleIdTokenVerifier.validatorFor(clientId))
        }
    }

    private val savedAppleTokens = mutableListOf<Pair<User, String>>()
    private val appleTokenService: AppleTokenService = mock(AppleTokenService::class.java) { invocation ->
        if (invocation.method.name == "save") {
            savedAppleTokens += invocation.getArgument<User>(0) to invocation.getArgument<String>(1)
        }
        null
    }

    private val service = CustomOAuth2UserService(
        userRepository = userRepository,
        adminInviteCodeService = adminInviteCodeService,
        adminBootstrap = AdminBootstrap(" TeamVoid0107@Gmail.com "),
        appleIdTokenVerifier = appleIdTokenVerifier,
        appleTokenService = appleTokenService,
    )

    @AfterEach
    fun tearDown() {
        RequestContextHolder.resetRequestAttributes()
    }

    @Test
    fun `status가 ACTIVE가 아닌 DataGSM 계정은 로그인이 거부된다`() {
        val userInfo = dataGsmUserInfo(status = "SUSPENDED")

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.requireActiveAccount(userInfo)
        }
        assert(exception.message?.contains("SUSPENDED") == true)
    }

    @Test
    fun `status가 ACTIVE인 DataGSM 계정은 통과한다`() {
        assertDoesNotThrow { service.requireActiveAccount(dataGsmUserInfo(status = "ACTIVE")) }
    }

    @Test
    fun `구글 계정은 status 검증 대상이 아니다`() {
        assertDoesNotThrow { service.requireActiveAccount(googleUserInfo("user@gmail.com")) }
    }

    @Test
    fun `이미 ADMIN인 계정은 통과하고 초대 코드를 소비하지 않는다`() {
        val admin = existingUser("admin@gmail.com", Role.ADMIN)

        val result = service.resolveAdminUser(googleUserInfo("admin@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")

        assertSame(admin, result)
        assertEquals(Role.ADMIN, result.role)
        assertTrue(consumeCalls.isEmpty())
    }

    @Test
    fun `부트스트랩 이메일은 대소문자와 공백을 무시하고 새 ADMIN 계정으로 저장된다`() {
        val result = service.resolveAdminUser(googleUserInfo("  TEAMVOID0107@gmail.COM "), AuthProvider.GOOGLE, null)

        assertEquals(Role.ADMIN, result.role)
        assertEquals(AdminType.STAFF, result.adminType)
        assertEquals(listOf(result), savedUsers)
        assertTrue(consumeCalls.isEmpty())
    }

    @Test
    fun `부트스트랩 이메일의 기존 계정은 ADMIN으로 승격되고 초대 코드를 소비하지 않는다`() {
        val student = existingUser("teamvoid0107@gmail.com", Role.STUDENT)

        val result = service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")

        assertSame(student, result)
        assertEquals(Role.ADMIN, result.role)
        assertEquals(AdminType.STAFF, result.adminType)
        assertTrue(consumeCalls.isEmpty())
    }

    @Test
    fun `유효한 초대 코드가 있으면 새 계정을 저장하지 않은 채로 consume에 넘기고 반환값을 쓴다`() {
        val result = service.resolveAdminUser(googleUserInfo("new@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")

        assertEquals(1, consumeCalls.size)
        val (code, candidate) = consumeCalls.single()
        assertEquals("K7Q2M9XA", code)
        assertEquals("new@gmail.com", candidate.email)
        assertEquals(AuthProvider.GOOGLE, candidate.provider)
        assertNull(candidate.id)
        assertSame(candidate, result)
        assertEquals(Role.ADMIN, result.role)
        assertNull(candidate.adminType, "초대 코드 경로의 관리자 유형은 consume이 코드에서 채운다")
        assertTrue(savedUsers.isEmpty(), "새 계정 저장은 consume 트랜잭션 안에서만 일어나야 한다")
    }

    @Test
    fun `유효한 초대 코드가 있으면 기존 STUDENT 계정이 승격된다`() {
        val student = existingUser("student@gmail.com", Role.STUDENT)

        val result = service.resolveAdminUser(googleUserInfo("student@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")

        assertSame(student, consumeCalls.single().second)
        assertSame(student, result)
        assertEquals(Role.ADMIN, result.role)
    }

    @Test
    fun `인원이 다 찼거나 만료된 초대 코드는 invalid_invite_code로 거부된다`() {
        consumeFailure = AdminInviteCodeException.Invalid()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("new@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")
        }

        assertEquals("invalid_invite_code", exception.error.errorCode)
        assertEquals(AdminInviteCodeException.Invalid().message, exception.message)
    }

    @Test
    fun `형식이 틀린 초대 코드도 invalid_invite_code로 거부된다`() {
        consumeFailure = AdminInviteCodeException.InvalidFormat()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("new@gmail.com"), AuthProvider.GOOGLE, "BAD")
        }

        assertEquals("invalid_invite_code", exception.error.errorCode)
    }

    @Test
    fun `관리자가 이미 있으면 부트스트랩 이메일의 새 계정은 not_admin으로 거부되고 저장되지 않는다`() {
        otherAdminExists = true

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("not_admin", exception.error.errorCode)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `관리자가 이미 있으면 부트스트랩 이메일도 초대 코드 경로로 넘어가 코드를 소비한다`() {
        otherAdminExists = true

        val result = service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")

        assertEquals("K7Q2M9XA", consumeCalls.single().first)
        assertEquals(Role.ADMIN, result.role)
    }

    @Test
    fun `강등된 부트스트랩 계정은 다른 관리자가 있는 동안 다시 승격되지 않는다`() {
        val demoted = existingUser("teamvoid0107@gmail.com", Role.STUDENT)
        otherAdminExists = true

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("not_admin", exception.error.errorCode)
        assertEquals(Role.STUDENT, demoted.role)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `관리자가 이미 있으면 부트스트랩 이메일의 LOCAL 계정은 local_account가 아니라 not_admin으로 거부된다`() {
        existingUser("teamvoid0107@gmail.com", Role.TEACHER, AuthProvider.LOCAL)
        otherAdminExists = true

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("not_admin", exception.error.errorCode)
    }

    @Test
    fun `부트스트랩 이메일이라도 기존 LOCAL 계정이면 local_account로 거부되고 저장되지 않는다`() {
        val local = existingUser("teamvoid0107@gmail.com", Role.TEACHER, AuthProvider.LOCAL)

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("teamvoid0107@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("local_account", exception.error.errorCode)
        assertEquals(Role.TEACHER, local.role)
        assertTrue(savedUsers.isEmpty())
        assertTrue(consumeCalls.isEmpty())
    }

    @Test
    fun `초대 코드가 있어도 기존 LOCAL 계정이면 local_account로 거부되고 consume을 호출하지 않는다`() {
        val local = existingUser("invitee@gmail.com", Role.STUDENT, AuthProvider.LOCAL)

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("invitee@gmail.com"), AuthProvider.GOOGLE, "K7Q2M9XA")
        }

        assertEquals("local_account", exception.error.errorCode)
        assertEquals(Role.STUDENT, local.role)
        assertTrue(consumeCalls.isEmpty())
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `기존 GOOGLE 계정은 DataGSM 관리자 로그인에서 초대 코드로 승격될 수 있다`() {
        val google = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.GOOGLE)

        val result = service.resolveAdminUser(dataGsmUserInfo(status = "ACTIVE"), AuthProvider.DATAGSM, "K7Q2M9XA")

        assertSame(google, consumeCalls.single().second)
        assertEquals(Role.ADMIN, result.role)
    }

    @Test
    fun `초대 코드가 없는 비관리자는 not_admin으로 거부된다`() {
        existingUser("student@gmail.com", Role.STUDENT)

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("student@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("not_admin", exception.error.errorCode)
        assertTrue(consumeCalls.isEmpty())
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `초대 코드가 없는 새 계정은 not_admin으로 거부되고 저장되지 않는다`() {
        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.resolveAdminUser(googleUserInfo("new@gmail.com"), AuthProvider.GOOGLE, null)
        }

        assertEquals("not_admin", exception.error.errorCode)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `비활성 DataGSM 계정으로 실패해도 세션의 초대 코드는 지워지고 소비되지 않는다`() {
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.ADMIN.name)
        request.session!!.setAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY, "K7Q2M9XA")
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        service.setRestOperations(userInfoEndpointReturning(dataGsmAttributes(status = "SUSPENDED")))

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(dataGsmUserRequest())
        }

        assertEquals("inactive_account", exception.error.errorCode)
        assertNull(request.session!!.getAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY))
        assertTrue(consumeCalls.isEmpty())
    }

    @Test
    fun `관리자 로그인 성공 시 세션의 초대 코드로 승격되고 세션 값은 지워진다`() {
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.ADMIN.name)
        request.session!!.setAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY, "K7Q2M9XA")
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        service.setRestOperations(userInfoEndpointReturning(dataGsmAttributes(status = "ACTIVE")))

        val principal = service.loadUser(dataGsmUserRequest())

        assertEquals("K7Q2M9XA", consumeCalls.single().first)
        assertEquals(AuthProvider.DATAGSM, consumeCalls.single().second.provider)
        assertEquals(Role.ADMIN, (principal as UserPrincipal).user.role)
        assertNull(request.session!!.getAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY))
        assertNull(request.session!!.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY))
    }

    @Test
    fun `학생 로그인에서는 세션에 초대 코드가 남아 있어도 무시하고 지운다`() {
        existingUser("student@gsm.hs.kr", Role.STUDENT)
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.CLIENT.name)
        request.session!!.setAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY, "K7Q2M9XA")
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        service.setRestOperations(userInfoEndpointReturning(dataGsmAttributes(status = "ACTIVE")))

        val principal = service.loadUser(dataGsmUserRequest())

        assertEquals(Role.STUDENT, (principal as UserPrincipal).user.role)
        assertTrue(consumeCalls.isEmpty())
        assertNull(request.session!!.getAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY))
    }

    @Test
    fun `사용자 정보 응답에 식별자 속성이 없으면 500 대신 OAuth2 실패로 바뀐다`() {
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.CLIENT.name)
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        service.setRestOperations(userInfoEndpointReturning(mapOf("status" to 200, "data" to dataGsmAttributes(status = "ACTIVE"))))

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(dataGsmUserRequest())
        }

        assertEquals("user_info_error", exception.error.errorCode)
        assertTrue(exception.cause is IllegalArgumentException)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `일반 로그인 세션으로 Apple 콜백이 오면 id_token을 보기도 전에 apple_admin_only로 거절한다`() {
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.CLIENT.name)
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com")))
        }

        assertEquals("apple_admin_only", exception.error.errorCode)
        assertEquals(0, appleDecoderCreations)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `DataGSM 학생회 학생이 처음 로그인하면 학생회 플래그가 켜진 채로 가입된다`() {
        val principal = clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = "STUDENT_COUNCIL"))

        val user = (principal as UserPrincipal).user
        assertEquals(Role.STUDENT, user.role)
        assertEquals(true, user.studentCouncil)
        assertTrue(user.isStudentCouncil)
    }

    @Test
    fun `DataGSM 일반 학생이 처음 로그인하면 학생회 플래그가 꺼진 채로 가입된다`() {
        val principal = clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = "GENERAL_STUDENT"))

        assertEquals(false, (principal as UserPrincipal).user.studentCouncil)
    }

    @Test
    fun `학생회 임기가 끝난 학생이 DataGSM으로 다시 로그인하면 플래그가 꺼진다`() {
        val student = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.DATAGSM).apply { studentCouncil = true }

        clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = "GENERAL_STUDENT"))

        assertEquals(false, student.studentCouncil)
        assertFalse(student.isStudentCouncil)
    }

    @Test
    fun `일반 학생이 학생회가 된 뒤 DataGSM으로 다시 로그인하면 플래그가 켜진다`() {
        val student = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.DATAGSM)

        clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = "STUDENT_COUNCIL"))

        assertEquals(true, student.studentCouncil)
    }

    @Test
    fun `같은 이메일의 LOCAL 계정이 있으면 DataGSM 일반 로그인은 local_account로 거부되고 계정을 바꾸지 않는다`() {
        val local = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.LOCAL)

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = "STUDENT_COUNCIL"))
        }

        assertEquals("local_account", exception.error.errorCode)
        assertEquals(CustomOAuth2UserService.LOCAL_ACCOUNT_CLIENT_MESSAGE, exception.message)
        assertEquals("기존", local.name)
        assertNull(local.studentNumber)
        assertNull(local.studentCouncil)
        assertFalse(local.isStudentCouncil)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `같은 이메일의 LOCAL 계정이 있으면 Google 일반 로그인도 local_account로 거부된다`() {
        existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.LOCAL)

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            clientLogin(
                mapOf("sub" to "1", "email" to "student@gsm.hs.kr", "name" to "홍길동"),
                registrationId = AuthController.PROVIDER_GOOGLE,
                signupRole = Role.STUDENT,
            )
        }

        assertEquals("local_account", exception.error.errorCode)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `일반 로그인의 local_account 거부도 로그인 유형 세션 값을 남겨 실패 핸들러가 사용자 앱으로 돌려보낸다`() {
        existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.LOCAL)

        assertFailsWith<OAuth2AuthenticationException> {
            clientLogin(dataGsmAttributes(status = "ACTIVE"))
        }

        val session = (RequestContextHolder.currentRequestAttributes() as ServletRequestAttributes).request.session!!
        assertEquals(AuthController.LoginType.CLIENT.name, session.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY))
    }

    @Test
    fun `관리자가 LOCAL 계정을 비활성화하면 같은 이메일의 소셜 로그인은 새 계정을 만든다`() {
        val local = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.LOCAL)
        // 관리자 비활성화는 회원 탈퇴(UserWithdrawalService)를 그대로 쓰고, 마지막에 이 메서드로 계정을 익명화한다.
        local.withdraw(LocalDateTime.now())

        val principal = clientLogin(
            mapOf("sub" to "1", "email" to "student@gsm.hs.kr", "name" to "홍길동"),
            registrationId = AuthController.PROVIDER_GOOGLE,
            signupRole = Role.STUDENT,
        )

        val user = (principal as UserPrincipal).user
        assertNotSame(local, user)
        assertEquals(listOf(user), savedUsers)
        assertEquals("student@gsm.hs.kr", user.email)
        assertEquals(AuthProvider.GOOGLE, user.provider)
        assertEquals(Role.STUDENT, user.role)
        assertEquals(AuthProvider.LOCAL, local.provider)
        assertTrue(local.isWithdrawn)
    }

    @Test
    fun `관리자가 비활성화한 LOCAL 계정의 이메일로 DataGSM 로그인해도 새 계정을 만든다`() {
        val local = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.LOCAL)
        local.withdraw(LocalDateTime.now())

        val user = (clientLogin(dataGsmAttributes(status = "ACTIVE")) as UserPrincipal).user

        assertNotSame(local, user)
        assertEquals(AuthProvider.DATAGSM, user.provider)
        assertEquals("student@gsm.hs.kr", user.email)
    }

    @Test
    fun `소셜로 가입한 기존 계정은 다른 소셜 제공자의 일반 로그인에서도 그대로 연결된다`() {
        val google = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.GOOGLE)

        val principal = clientLogin(dataGsmAttributes(status = "ACTIVE"))

        assertSame(google, (principal as UserPrincipal).user)
        assertEquals(listOf(google), savedUsers)
    }

    @Test
    fun `소셜로 가입한 기존 계정은 같은 제공자의 일반 로그인에서 그대로 연결된다`() {
        val dataGsm = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.DATAGSM)

        val principal = clientLogin(dataGsmAttributes(status = "ACTIVE"))

        assertSame(dataGsm, (principal as UserPrincipal).user)
        assertEquals(listOf(dataGsm), savedUsers)
    }

    @Test
    fun `DataGSM 응답의 student 객체에 role이 없으면 기존 학생회 플래그를 끈다`() {
        val student = existingUser("student@gsm.hs.kr", Role.STUDENT, AuthProvider.DATAGSM).apply { studentCouncil = true }

        clientLogin(dataGsmAttributes(status = "ACTIVE", studentRole = null))

        assertEquals(false, student.studentCouncil)
    }

    @Test
    fun `DataGSM 선생님 계정은 학생회가 아니다`() {
        val principal = clientLogin(dataGsmAttributes(status = "ACTIVE", objectType = "TEACHER", studentRole = null))

        val user = (principal as UserPrincipal).user
        assertEquals(Role.TEACHER, user.role)
        assertEquals(false, user.studentCouncil)
        assertFalse(user.isStudentCouncil)
    }

    @Test
    fun `구글 로그인은 기존 학생회 플래그를 바꾸지 않는다`() {
        val student = existingUser("student@gsm.hs.kr", Role.STUDENT).apply { studentCouncil = true }

        clientLogin(mapOf("sub" to "1", "email" to "student@gsm.hs.kr", "name" to "홍길동"), registrationId = AuthController.PROVIDER_GOOGLE)

        assertEquals(true, student.studentCouncil)
    }

    @Test
    fun `구글로 새로 가입한 학생은 학생회 플래그가 비어 있다`() {
        val principal = clientLogin(
            mapOf("sub" to "1", "email" to "new@gmail.com", "name" to "홍길동"),
            registrationId = AuthController.PROVIDER_GOOGLE,
            signupRole = Role.STUDENT,
        )

        val user = (principal as UserPrincipal).user
        assertNull(user.studentCouncil)
        assertFalse(user.isStudentCouncil)
    }

    private fun clientLogin(
        attributes: Map<String, Any>,
        registrationId: String = AuthController.PROVIDER_DATAGSM,
        signupRole: Role? = null,
    ): OAuth2User {
        val request = MockHttpServletRequest()
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.CLIENT.name)
        signupRole?.let { request.session!!.setAttribute(AuthController.SIGNUP_ROLE_SESSION_KEY, it.name) }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        service.setRestOperations(userInfoEndpointReturning(attributes))
        return service.loadUser(userRequest(registrationId, if (registrationId == AuthController.PROVIDER_GOOGLE) "sub" else "id"))
    }

    @Test
    fun `login_type이 없는 세션의 Apple 콜백도 apple_admin_only로 거절한다`() {
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest()))

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com")))
        }

        assertEquals("apple_admin_only", exception.error.errorCode)
    }

    @Test
    fun `Apple 관리자 로그인은 부트스트랩 규칙으로 APPLE 계정을 만들고 이름이 없으면 이메일 앞부분을 쓴다`() {
        val request = adminLoginRequest()

        val principal = service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com", emailVerified = "true")))

        val user = (principal as UserPrincipal).user
        assertEquals(Role.ADMIN, user.role)
        assertEquals(AuthProvider.APPLE, user.provider)
        assertEquals("apple-sub", user.providerId)
        assertEquals("teamvoid0107", user.name)
        assertEquals("apple-sub", principal.attributes["sub"])
        // VOID 팀 계정이므로 JWT 필터와 같은 규칙으로 ADMIN_STAFF 없이 ROLE_ADMIN만 받는다.
        assertEquals(AdminType.STAFF, user.adminType)
        assertEquals(listOf("ROLE_ADMIN"), principal.authorities.map { it.authority })
        assertNull(request.session!!.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY))
    }

    @Test
    fun `Apple 관리자 로그인에 성공하면 탈퇴 때 폐기할 Apple refresh token을 저장한다`() {
        val existing = existingUser("admin@icloud.com", Role.ADMIN)
        adminLoginRequest()

        service.loadUser(appleUserRequest(appleIdToken(email = "admin@icloud.com")))

        assertEquals(listOf(existing to "apple-refresh"), savedAppleTokens)
    }

    @Test
    fun `Apple이 refresh token을 주지 않아도 로그인은 되고 저장만 건너뛴다`() {
        existingUser("admin@icloud.com", Role.ADMIN)
        adminLoginRequest()

        service.loadUser(appleUserRequest(appleIdToken(email = "admin@icloud.com"), refreshToken = null))

        assertTrue(savedAppleTokens.isEmpty())
    }

    @Test
    fun `관리자로 확인되지 않은 Apple 로그인은 refresh token을 저장하지 않는다`() {
        otherAdminExists = true
        adminLoginRequest()

        assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "someone@icloud.com")))
        }

        assertTrue(savedAppleTokens.isEmpty())
    }

    @Test
    fun `Apple 최초 인가의 user 파라미터 이름으로 기존 관리자 이름을 갱신한다`() {
        existingUser("admin@icloud.com", Role.ADMIN)
        val request = adminLoginRequest()
        request.addParameter("user", """{"name":{"firstName":"길동","lastName":"홍"},"email":"admin@icloud.com"}""")

        val principal = service.loadUser(appleUserRequest(appleIdToken(email = "admin@icloud.com")))

        assertEquals("홍길동", (principal as UserPrincipal).user.name)
    }

    @Test
    fun `Apple 재로그인에서 이름을 받지 못하면 기존 관리자 이름을 대체값으로 덮어쓰지 않는다`() {
        existingUser("admin@icloud.com", Role.ADMIN)
        adminLoginRequest()

        val principal = service.loadUser(appleUserRequest(appleIdToken(email = "admin@icloud.com")))

        assertEquals("기존", (principal as UserPrincipal).user.name)
    }

    @Test
    fun `Apple 관리자 로그인도 관리자가 아니고 초대 코드가 없으면 not_admin으로 거절한다`() {
        otherAdminExists = true
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "someone@icloud.com")))
        }

        assertEquals("not_admin", exception.error.errorCode)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `Apple id_token의 aud가 다르면 내부 메시지 없이 invalid_id_token으로 거절한다`() {
        existingUser("admin@icloud.com", Role.ADMIN)
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "admin@icloud.com", audience = "other.client")))
        }

        assertEquals("invalid_id_token", exception.error.errorCode)
        assertEquals("Apple 인증 정보를 확인하지 못했습니다", exception.message)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `Apple id_token의 iss가 Apple이 아니면 invalid_id_token으로 거절한다`() {
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com", issuer = "https://evil.example.com")))
        }

        assertEquals("invalid_id_token", exception.error.errorCode)
    }

    @Test
    fun `Apple id_token이 다른 키로 서명됐으면 invalid_id_token으로 거절한다`() {
        adminLoginRequest()
        val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com", signingKey = otherKey)))
        }

        assertEquals("invalid_id_token", exception.error.errorCode)
    }

    @Test
    fun `Apple 토큰 응답에 id_token이 없으면 invalid_id_token으로 거절한다`() {
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(null))
        }

        assertEquals("invalid_id_token", exception.error.errorCode)
    }

    @Test
    fun `Apple 이메일이 인증되지 않았으면 unverified_email로 거절한다`() {
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = "teamvoid0107@gmail.com", emailVerified = false)))
        }

        assertEquals("unverified_email", exception.error.errorCode)
        assertTrue(savedUsers.isEmpty())
    }

    @Test
    fun `Apple id_token에 email이 없으면 missing_attribute로 거절한다`() {
        adminLoginRequest()

        val exception = assertFailsWith<OAuth2AuthenticationException> {
            service.loadUser(appleUserRequest(appleIdToken(email = null)))
        }

        assertEquals("missing_attribute", exception.error.errorCode)
    }

    @Test
    fun `Apple 관리자 로그인에 초대 코드가 있으면 APPLE 계정으로 코드를 사용해 등록하고 세션에서 코드를 지운다`() {
        otherAdminExists = true
        val request = adminLoginRequest()
        request.session!!.setAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY, "INVITE")

        val principal = service.loadUser(appleUserRequest(appleIdToken(email = "new@icloud.com")))

        val user = (principal as UserPrincipal).user
        assertEquals(listOf("INVITE" to user), consumeCalls)
        assertEquals(AuthProvider.APPLE, user.provider)
        assertEquals(AuthController.LoginType.ADMIN, principal.loginType)
        assertNull(request.session!!.getAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY))
    }

    private fun adminLoginRequest(): MockHttpServletRequest {
        val request = MockHttpServletRequest("POST", "/login/oauth2/code/apple")
        request.session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.ADMIN.name)
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        return request
    }

    private fun appleIdToken(
        email: String?,
        emailVerified: Any = true,
        audience: String = APPLE_CLIENT_ID,
        issuer: String = AppleIdTokenVerifier.ISSUER,
        signingKey: KeyPair = appleKeyPair,
    ): String {
        val now = Instant.now()
        return Jwts.builder()
            .issuer(issuer)
            .subject("apple-sub")
            .audience().single(audience)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plusSeconds(600)))
            .apply { if (email != null) claim("email", email) }
            .claim("email_verified", emailVerified)
            .signWith(signingKey.private, Jwts.SIG.RS256)
            .compact()
    }

    private fun appleUserRequest(idToken: String?, refreshToken: String? = "apple-refresh"): OAuth2UserRequest {
        val registration = ClientRegistration.withRegistrationId(AuthController.PROVIDER_APPLE)
            .clientId(APPLE_CLIENT_ID)
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://localhost/login/oauth2/code/apple")
            .authorizationUri("https://appleid.apple.com/auth/authorize")
            .tokenUri("https://appleid.apple.com/auth/token")
            .userNameAttributeName("sub")
            .build()
        val accessToken = OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "token",
            Instant.now(),
            Instant.now().plusSeconds(60),
        )
        val additionalParameters: Map<String, Any> = buildMap {
            if (idToken != null) put("id_token", idToken)
            if (refreshToken != null) put(DelegatingAuthorizationCodeTokenResponseClient.APPLE_REFRESH_TOKEN_PARAMETER, refreshToken)
        }
        return OAuth2UserRequest(registration, accessToken, additionalParameters)
    }

    private fun existingUser(email: String, role: Role, provider: AuthProvider = AuthProvider.GOOGLE): User = User(
        id = (usersByEmail.size + 1).toLong(),
        email = email,
        name = "기존",
        provider = provider,
        providerId = if (provider == AuthProvider.LOCAL) null else "p-$email",
        password = if (provider == AuthProvider.LOCAL) "{bcrypt}attacker" else null,
        role = role,
    ).also { usersByEmail[email] = it }

    private fun googleUserInfo(email: String) = GoogleOAuth2UserInfo(
        mapOf("sub" to "1", "email" to email, "name" to "홍길동"),
    )

    private fun dataGsmUserInfo(status: String) = DataGsmOAuth2UserInfo(dataGsmAttributes(status))

    private fun dataGsmAttributes(
        status: String,
        objectType: String = "STUDENT",
        studentRole: String? = null,
    ): Map<String, Any> {
        val person = buildMap<String, Any> {
            put("name", "홍길동")
            studentRole?.let { put("role", it) }
        }
        return mapOf(
            "id" to "1",
            "email" to "student@gsm.hs.kr",
            "status" to status,
            "objectType" to objectType,
            (if (objectType == "TEACHER") "teacher" else "student") to person,
        )
    }

    private fun userInfoEndpointReturning(attributes: Map<String, Any>): RestOperations = mock(RestOperations::class.java) { invocation ->
        if (invocation.method.name == "exchange") ResponseEntity.ok(attributes) else null
    }

    private fun dataGsmUserRequest(): OAuth2UserRequest = userRequest(AuthController.PROVIDER_DATAGSM, "id")

    private fun userRequest(registrationId: String, userNameAttribute: String): OAuth2UserRequest {
        val registration = ClientRegistration.withRegistrationId(registrationId)
            .clientId("client")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://localhost/login/oauth2/code/$registrationId")
            .authorizationUri("http://localhost/authorize")
            .tokenUri("http://localhost/token")
            .userInfoUri("http://localhost/userinfo")
            .userNameAttributeName(userNameAttribute)
            .build()
        val accessToken = OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "token",
            Instant.now(),
            Instant.now().plusSeconds(60),
        )
        return OAuth2UserRequest(registration, accessToken)
    }

    companion object {
        private const val APPLE_CLIENT_ID = "kr.void.taekbae.admin"
    }
}
