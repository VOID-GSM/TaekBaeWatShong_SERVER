package com.example.taekbaewatshongserver.global.config

import com.example.taekbaewatshongserver.domain.admin.controller.AdminLocalAccountController
import com.example.taekbaewatshongserver.domain.admin.dto.response.AdminLocalAccountListResponse
import com.example.taekbaewatshongserver.domain.admin.service.AdminLocalAccountService
import com.example.taekbaewatshongserver.domain.kiosk.controller.KioskAlertController
import com.example.taekbaewatshongserver.domain.kiosk.controller.KioskSessionController
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResult
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertListResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskAlertService
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.parcel.controller.ParcelDelegateController
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelDelegateCandidateListResponse
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelDelegateService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.JsonAuthenticationEntryPoint
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.example.taekbaewatshongserver.global.security.oauth.AppleClientSecretGenerator
import com.example.taekbaewatshongserver.global.security.oauth.AppleOAuth2Properties
import com.example.taekbaewatshongserver.global.security.oauth.CustomOAuth2UserService
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationFailureHandler
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationSuccessHandler
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.options
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import java.time.LocalDateTime
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 실제 [SecurityConfig] 필터 체인만 띄워 접근 규칙을 확인한다. 컨트롤러는 경로만 같은 대역이거나 서비스를 목으로 둔 실제 컨트롤러라 DB가 필요 없다.
 */
@SpringJUnitWebConfig(SecurityConfigTest.TestConfig::class)
class SecurityConfigTest {

    @Autowired
    private lateinit var context: WebApplicationContext

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var kioskAlertService: KioskAlertService

    @Autowired
    private lateinit var kioskSessionService: KioskSessionService

    @Autowired
    private lateinit var parcelDelegateService: ParcelDelegateService

    @Autowired
    private lateinit var adminLocalAccountService: AdminLocalAccountService

    @Autowired
    private lateinit var oAuth2AuthenticationFailureHandler: OAuth2AuthenticationFailureHandler

    private lateinit var mockMvc: MockMvc

    private val expiredToken = JwtTokenProvider(SECRET, -60_000L).createToken(USER_ID, "user@gsm.hs.kr")
    private val forgedToken = JwtTokenProvider("another-secret-another-secret-another-secret", 60_000L).createToken(USER_ID, "user@gsm.hs.kr")

    @BeforeEach
    fun setUp() {
        reset(userRepository, kioskAlertService, kioskSessionService, parcelDelegateService, adminLocalAccountService, oAuth2AuthenticationFailureHandler)
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    @Test
    fun `refresh는 토큰 없이 호출할 수 있다`() {
        mockMvc.post("/auth/refresh").andExpect { status { isOk() } }
    }

    @Test
    fun `refresh에 만료된 Bearer 헤더가 실려 있어도 필터가 막지 않는다`() {
        mockMvc.post("/auth/refresh") { header("Authorization", "Bearer $expiredToken") }
            .andExpect { status { isOk() } }
    }

    @Test
    fun `refresh에 서명이 틀린 Bearer 헤더가 실려 있어도 필터가 막지 않는다`() {
        mockMvc.post("/auth/refresh") { header("Authorization", "Bearer $forgedToken") }
            .andExpect { status { isOk() } }
    }

    @Test
    fun `logout은 Spring 기본 LogoutFilter가 아니라 컨트롤러에 도달한다`() {
        mockMvc.post("/auth/logout").andExpect {
            status { isNoContent() }
            header { doesNotExist("Location") }
        }
    }

    @Test
    fun `logout에 만료된 Bearer 헤더가 실려 있어도 컨트롤러에 도달한다`() {
        mockMvc.post("/auth/logout") { header("Authorization", "Bearer $expiredToken") }
            .andExpect { status { isNoContent() } }
    }

    @Test
    fun `허용 목록에 없는 경로는 토큰이 없거나 만료·위조면 리다이렉트 없이 401과 message 본문을 준다`() {
        listOf(null, expiredToken, forgedToken, "not-a-jwt").forEach { token ->
            mockMvc.post("/protected") { token?.let { header("Authorization", "Bearer $it") } }
                .andExpectUnauthorized()
        }
    }

    @Test
    fun `탈퇴한 계정의 남은 액세스 토큰은 401이다`() {
        givenUser(STUDENT_ID, Role.STUDENT).withdrawnAt = LocalDateTime.now()

        mockMvc.post("/protected") { header("Authorization", "Bearer ${validToken(STUDENT_ID)}") }
            .andExpectUnauthorized()
    }

    @Test
    fun `DB에 없는 사용자의 토큰은 401이다`() {
        mockMvc.post("/protected") { header("Authorization", "Bearer ${validToken(USER_ID)}") }
            .andExpectUnauthorized()
    }

    @Test
    fun `소셜 로그인 시작 경로는 401이 아니라 그대로 provider 인가 화면으로 302 리다이렉트된다`() {
        mockMvc.get("/oauth2/authorization/google").andExpect {
            status { isFound() }
            redirectedUrlPattern("https://accounts.google.com/**")
        }
    }

    @Test
    fun `소셜 로그인 콜백은 401 진입점이 아니라 실패 핸들러로 간다`() {
        mockMvc.get("/login/oauth2/code/google") {
            param("code", "code")
            param("state", "state")
        }.andExpect { status { isOk() } }

        val calledHandler = mockingDetails(oAuth2AuthenticationFailureHandler).invocations
            .any { it.method.name == "onAuthenticationFailure" }
        assertTrue(calledHandler, "실패 핸들러가 호출되지 않음")
    }

    @Test
    fun `진입점을 지정했으므로 Spring 기본 로그인 페이지는 만들어지지 않는다`() {
        val body = mockMvc.get("/login").andReturn().response.contentAsString
        assertTrue("<form" !in body, body)
    }

    @Test
    fun `허용된 출처의 refresh·logout 사전 요청은 CORS를 통과한다`() {
        listOf("/auth/refresh", "/auth/logout").forEach { path ->
            mockMvc.options(path) {
                header("Origin", ALLOWED_ORIGIN)
                header("Access-Control-Request-Method", "POST")
                header("Access-Control-Request-Headers", "content-type")
            }.andExpect {
                status { isOk() }
                header { string("Access-Control-Allow-Origin", ALLOWED_ORIGIN) }
            }
        }
    }

    @Test
    fun `허용되지 않은 출처의 refresh 사전 요청은 거부된다`() {
        mockMvc.options("/auth/refresh") {
            header("Origin", "https://evil.example.com")
            header("Access-Control-Request-Method", "POST")
        }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `챗봇 경로는 허용 목록에 없어 토큰 없이는 컨트롤러에 닿지 않고 401이다`() {
        mockMvc.post("/chatbot/sessions").andExpectUnauthorized()
        mockMvc.get("/chatbot/sessions/active").andExpectUnauthorized()
    }

    @Test
    fun `챗봇 경로는 서명이 틀린 토큰으로도 컨트롤러에 닿지 않는다`() {
        mockMvc.post("/chatbot/sessions") { header("Authorization", "Bearer $forgedToken") }
            .andExpectUnauthorized()
    }

    @Test
    fun `hasRole STUDENT 게이트는 학생만 통과시키고 선생님·관리자는 403이다`() {
        givenUser(STUDENT_ID, Role.STUDENT)
        givenUser(TEACHER_ID, Role.TEACHER)
        givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)

        mockMvc.post("/chatbot/sessions") { header("Authorization", "Bearer ${validToken(STUDENT_ID)}") }
            .andExpect { status { isOk() } }
        listOf(TEACHER_ID, ADMIN_ID).forEach { id ->
            mockMvc.post("/chatbot/sessions") { header("Authorization", "Bearer ${validToken(id)}") }
                .andExpect { status { isForbidden() } }
        }
    }

    @Test
    fun `학생회 학생도 STUDENT 권한만 받아 학생 게이트를 그대로 통과한다`() {
        givenUser(STUDENT_ID, Role.STUDENT).studentCouncil = true

        mockMvc.post("/chatbot/sessions") { header("Authorization", "Bearer ${validToken(STUDENT_ID)}") }
            .andExpect { status { isOk() } }
    }

    @Test
    fun `키오스크 기록 API 3개는 모두 학생생활안전부 관리자를 통과시킨다`() {
        givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)
        `when`(kioskAlertService.createAlert(any(), any(), any())).thenReturn(KioskAlertCreateResult(KioskAlertCreateResponse(id = 1L), created = true))
        `when`(kioskAlertService.getAlerts()).thenReturn(KioskAlertListResponse(alerts = emptyList()))
        `when`(kioskAlertService.getAlertImage(1L)).thenReturn(JPEG_BYTES)
        val token = validToken(ADMIN_ID)

        mockMvc.multipart(KIOSK_ALERTS) {
            file("image", JPEG_BYTES)
            param("occurredAt", "2026-12-16T14:30:00")
            header("Authorization", "Bearer $token")
        }.andExpect { status { isCreated() } }
        mockMvc.get(KIOSK_ALERTS) { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }
        mockMvc.get(KIOSK_ALERT_IMAGE) { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }

        verify(kioskAlertService).createAlert(any(), eq("2026-12-16T14:30:00"), isNull())
        verify(kioskAlertService).getAlerts()
        verify(kioskAlertService).getAlertImage(1L)
    }

    @Test
    fun `키오스크 계정은 기록을 올릴 수만 있고 목록과 사진은 볼 수 없다`() {
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)
        `when`(kioskAlertService.createAlert(any(), any(), any())).thenReturn(KioskAlertCreateResult(KioskAlertCreateResponse(id = 1L), created = true))
        val token = validToken(KIOSK_ADMIN_ID)

        mockMvc.multipart(KIOSK_ALERTS) {
            file("image", JPEG_BYTES)
            param("occurredAt", "2026-12-16T14:30:00")
            header("Authorization", "Bearer $token")
        }.andExpect { status { isCreated() } }
        listOf(KIOSK_ALERTS, KIOSK_ALERT_IMAGE).forEach { path ->
            mockMvc.get(path) { header("Authorization", "Bearer $token") }
                .andExpect { status { isForbidden() } }
        }

        verify(kioskAlertService).createAlert(any(), eq("2026-12-16T14:30:00"), isNull())
        verifyNoMoreInteractions(kioskAlertService)
    }

    @Test
    fun `키오스크 기록 API 3개는 STAFF·KIOSK가 아닌 관리자·선생님·학생에게 403이고 서비스까지 가지 않는다`() {
        givenUser(DRIVER_ADMIN_ID, Role.ADMIN, AdminType.DRIVER)
        givenUser(UNTYPED_ADMIN_ID, Role.ADMIN)
        givenUser(TEACHER_ID, Role.TEACHER)
        givenUser(STUDENT_ID, Role.STUDENT)
        givenUser(COUNCIL_STUDENT_ID, Role.STUDENT).studentCouncil = true
        // 관리자에서 내려온 뒤 adminType만 남은 행. 권한은 role == ADMIN일 때만 붙으므로 통과하면 안 된다.
        givenUser(DEMOTED_TEACHER_ID, Role.TEACHER, AdminType.STAFF)

        listOf(DRIVER_ADMIN_ID, UNTYPED_ADMIN_ID, TEACHER_ID, STUDENT_ID, COUNCIL_STUDENT_ID, DEMOTED_TEACHER_ID).forEach { id ->
            val token = validToken(id)
            mockMvc.multipart(KIOSK_ALERTS) {
                file("image", JPEG_BYTES)
                param("occurredAt", "2026-12-16T14:30:00")
                header("Authorization", "Bearer $token")
            }.andExpect { status { isForbidden() } }
            mockMvc.get(KIOSK_ALERTS) { header("Authorization", "Bearer $token") }
                .andExpect { status { isForbidden() } }
            mockMvc.get(KIOSK_ALERT_IMAGE) { header("Authorization", "Bearer $token") }
                .andExpect { status { isForbidden() } }
        }

        verifyNoInteractions(kioskAlertService)
    }

    @Test
    fun `키오스크 업로드는 STAFF·KIOSK가 아니면 파트가 모두 빠져도 400이 아니라 403이다`() {
        givenUser(DRIVER_ADMIN_ID, Role.ADMIN, AdminType.DRIVER)

        mockMvc.multipart(KIOSK_ALERTS) { header("Authorization", "Bearer ${validToken(DRIVER_ADMIN_ID)}") }
            .andExpect { status { isForbidden() } }

        verifyNoInteractions(kioskAlertService)
    }

    @Test
    fun `키오스크 기록 경로는 허용 목록에 걸리지 않아 토큰이 없거나 위조면 컨트롤러 매핑 전에 401이다`() {
        listOf(null, forgedToken).forEach { token ->
            val results = listOf(
                mockMvc.multipart(KIOSK_ALERTS) {
                    file("image", JPEG_BYTES)
                    param("occurredAt", "2026-12-16T14:30:00")
                    token?.let { header("Authorization", "Bearer $it") }
                },
                mockMvc.get(KIOSK_ALERTS) { token?.let { header("Authorization", "Bearer $it") } },
                mockMvc.get(KIOSK_ALERT_IMAGE) { token?.let { header("Authorization", "Bearer $it") } },
            )
            results.forEach { result ->
                result.andExpectUnauthorized()
                // 메서드 보안(@PreAuthorize)도 익명 사용자에게 401을 주므로, 필터 단계에서 막혔다는 것은 핸들러가 정해지지 않았는지로 확인한다.
                assertNull(result.andReturn().handler)
            }
        }

        verifyNoInteractions(kioskAlertService)
    }

    @Test
    fun `키오스크 계정은 스캔·내 정보 조회에는 닿는다`() {
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)
        val token = validToken(KIOSK_ADMIN_ID)

        mockMvc.patch("/parcel/kiosk/scan") { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }
        mockMvc.get("/api/users/me") { header("Authorization", "Bearer $token") }
            .andExpect { status { isOk() } }
    }

    @Test
    fun `키오스크 계정은 로그인만 요구하는 다른 API에 403이고 컨트롤러까지 가지 않는다`() {
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)
        val token = validToken(KIOSK_ADMIN_ID)

        val results = listOf(
            mockMvc.delete("/api/users/me") { header("Authorization", "Bearer $token") },
            mockMvc.post("/protected") { header("Authorization", "Bearer $token") },
        )
        results.forEach { result ->
            result.andExpect { status { isForbidden() } }
            assertNull(result.andReturn().handler)
        }
    }

    @Test
    fun `키오스크가 아닌 사용자는 로그인만 요구하는 API를 그대로 쓴다`() {
        givenUser(STUDENT_ID, Role.STUDENT)
        givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)

        listOf(STUDENT_ID, ADMIN_ID).forEach { id ->
            val token = validToken(id)
            mockMvc.post("/protected") { header("Authorization", "Bearer $token") }
                .andExpect { status { isOk() } }
            mockMvc.delete("/api/users/me") { header("Authorization", "Bearer $token") }
                .andExpect { status { isNoContent() } }
        }
    }

    @Test
    fun `토큰이 없거나 만료되면 키오스크용으로 연 경로도 401이다`() {
        listOf(null, expiredToken).forEach { token ->
            mockMvc.patch("/parcel/kiosk/scan") { token?.let { header("Authorization", "Bearer $it") } }
                .andExpectUnauthorized()
            mockMvc.get("/api/users/me") { token?.let { header("Authorization", "Bearer $it") } }
                .andExpectUnauthorized()
        }
    }

    @Test
    fun `키오스크 계정이 키오스크 외 API를 부르면 401이 아니라 403이다`() {
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)

        mockMvc.post("/protected") { header("Authorization", "Bearer ${validToken(KIOSK_ADMIN_ID)}") }
            .andExpect {
                status { isForbidden() }
                header { doesNotExist("WWW-Authenticate") }
            }
    }

    @Test
    fun `허용된 출처에서 온 요청의 401에도 CORS 헤더가 붙어 웹 앱이 상태 코드를 읽을 수 있다`() {
        mockMvc.get("/api/users/me") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isUnauthorized() }
            header { string("Access-Control-Allow-Origin", ALLOWED_ORIGIN) }
        }
    }

    @Test
    fun `키오스크 계정은 세션 종료 API에 닿고 세션 헤더가 서비스로 넘어간다`() {
        val kiosk = givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)

        mockMvc.delete(KIOSK_SESSION) {
            header("Authorization", "Bearer ${validToken(KIOSK_ADMIN_ID)}")
            header(KioskSessionService.HEADER, "session-token")
        }.andExpect { status { isNoContent() } }

        verify(kioskSessionService).close(kiosk, "session-token")
    }

    @Test
    fun `세션 종료 API는 키오스크가 아닌 학생생활안전부 관리자·학생에게 403이다`() {
        givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)
        givenUser(STUDENT_ID, Role.STUDENT)

        listOf(ADMIN_ID, STUDENT_ID).forEach { id ->
            mockMvc.delete(KIOSK_SESSION) { header("Authorization", "Bearer ${validToken(id)}") }
                .andExpect { status { isForbidden() } }
        }

        verifyNoInteractions(kioskSessionService)
    }

    @Test
    fun `대리 수령인 검색은 학생·선생님·학생생활안전부 관리자를 통과시킨다`() {
        givenUser(STUDENT_ID, Role.STUDENT)
        givenUser(TEACHER_ID, Role.TEACHER)
        givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)

        listOf(STUDENT_ID, TEACHER_ID, ADMIN_ID).forEach { id ->
            mockMvc.get(DELEGATE_CANDIDATES) {
                param("keyword", "홍길")
                header("Authorization", "Bearer ${validToken(id)}")
            }.andExpect {
                status { isOk() }
                jsonPath("$.candidates") { isEmpty() }
            }
        }

        assertEquals(3, mockingDetails(parcelDelegateService).invocations.count { it.method.name == "searchCandidates" })
    }

    @Test
    fun `대리 수령인 검색은 택배기사·유형 미지정 관리자·키오스크 계정에 403이고 서비스까지 가지 않는다`() {
        givenUser(DRIVER_ADMIN_ID, Role.ADMIN, AdminType.DRIVER)
        givenUser(UNTYPED_ADMIN_ID, Role.ADMIN)
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)

        listOf(DRIVER_ADMIN_ID, UNTYPED_ADMIN_ID, KIOSK_ADMIN_ID).forEach { id ->
            mockMvc.get(DELEGATE_CANDIDATES) {
                param("keyword", "홍길")
                header("Authorization", "Bearer ${validToken(id)}")
            }.andExpect { status { isForbidden() } }
        }

        verifyNoInteractions(parcelDelegateService)
    }

    @Test
    fun `대리 수령인 검색은 토큰이 없으면 401이다`() {
        mockMvc.get(DELEGATE_CANDIDATES) { param("keyword", "홍길") }
            .andExpectUnauthorized()

        verifyNoInteractions(parcelDelegateService)
    }

    @Test
    fun `이메일 가입 계정 조회·비활성화는 학생생활안전부 관리자를 통과시킨다`() {
        val staff = givenUser(ADMIN_ID, Role.ADMIN, AdminType.STAFF)
        val token = validToken(ADMIN_ID)

        mockMvc.get(LOCAL_ACCOUNTS) {
            param("email", "student@gsm.hs.kr")
            header("Authorization", "Bearer $token")
        }.andExpect {
            status { isOk() }
            jsonPath("$.accounts") { isEmpty() }
        }
        mockMvc.delete("$LOCAL_ACCOUNTS/20") { header("Authorization", "Bearer $token") }
            .andExpect { status { isNoContent() } }

        verify(adminLocalAccountService).search("student@gsm.hs.kr")
        verify(adminLocalAccountService).deactivate(staff, 20L)
    }

    @Test
    fun `이메일 가입 계정 조회·비활성화는 택배기사·유형 미지정 관리자·키오스크·선생님·학생에게 403이고 서비스까지 가지 않는다`() {
        givenUser(DRIVER_ADMIN_ID, Role.ADMIN, AdminType.DRIVER)
        givenUser(UNTYPED_ADMIN_ID, Role.ADMIN)
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)
        givenUser(TEACHER_ID, Role.TEACHER)
        givenUser(STUDENT_ID, Role.STUDENT)
        givenUser(COUNCIL_STUDENT_ID, Role.STUDENT).studentCouncil = true

        listOf(DRIVER_ADMIN_ID, UNTYPED_ADMIN_ID, KIOSK_ADMIN_ID, TEACHER_ID, STUDENT_ID, COUNCIL_STUDENT_ID).forEach { id ->
            val token = validToken(id)
            mockMvc.get(LOCAL_ACCOUNTS) {
                param("email", "student@gsm.hs.kr")
                header("Authorization", "Bearer $token")
            }.andExpect { status { isForbidden() } }
            mockMvc.delete("$LOCAL_ACCOUNTS/20") { header("Authorization", "Bearer $token") }
                .andExpect { status { isForbidden() } }
        }

        verifyNoInteractions(adminLocalAccountService)
    }

    @Test
    fun `키오스크 계정은 이메일 가입 계정 경로에 필터 단계에서 막힌다`() {
        givenUser(KIOSK_ADMIN_ID, Role.ADMIN, AdminType.KIOSK)
        val token = validToken(KIOSK_ADMIN_ID)

        val results = listOf(
            mockMvc.get(LOCAL_ACCOUNTS) {
                param("email", "student@gsm.hs.kr")
                header("Authorization", "Bearer $token")
            },
            mockMvc.delete("$LOCAL_ACCOUNTS/20") { header("Authorization", "Bearer $token") },
        )
        results.forEach { result ->
            result.andExpect { status { isForbidden() } }
            assertNull(result.andReturn().handler)
        }
    }

    @Test
    fun `이메일 가입 계정 경로는 허용 목록에 걸리지 않아 토큰이 없거나 위조면 401이다`() {
        listOf(null, forgedToken).forEach { token ->
            val results = listOf(
                mockMvc.get(LOCAL_ACCOUNTS) {
                    param("email", "student@gsm.hs.kr")
                    token?.let { header("Authorization", "Bearer $it") }
                },
                mockMvc.delete("$LOCAL_ACCOUNTS/20") { token?.let { header("Authorization", "Bearer $it") } },
            )
            results.forEach { result ->
                result.andExpectUnauthorized()
                assertNull(result.andReturn().handler)
            }
        }

        verifyNoInteractions(adminLocalAccountService)
    }

    private fun givenUser(id: Long, role: Role, adminType: AdminType? = null): User {
        val user = User(id = id, email = "u$id@gsm.hs.kr", name = "사용자$id", provider = AuthProvider.DATAGSM, role = role, adminType = adminType)
        `when`(userRepository.findById(id)).thenReturn(Optional.of(user))
        return user
    }

    private fun validToken(id: Long) = JwtTokenProvider(SECRET, 60_000L).createToken(id, "u$id@gsm.hs.kr")

    private fun ResultActionsDsl.andExpectUnauthorized(): ResultActionsDsl = andExpect {
        status { isUnauthorized() }
        header { doesNotExist("Location") }
        header { string("WWW-Authenticate", "Bearer") }
        content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
        jsonPath("$.message") { value(JsonAuthenticationEntryPoint.MESSAGE) }
    }

    @RestController
    class StubController {
        @PostMapping("/auth/refresh")
        fun refresh(): ResponseEntity<String> = ResponseEntity.ok("refreshed")

        @PostMapping("/auth/logout")
        fun logout(): ResponseEntity<Void> = ResponseEntity.noContent().build()

        @PostMapping("/protected")
        fun protectedEndpoint(): ResponseEntity<String> = ResponseEntity.ok("protected")

        // ChatbotController와 같은 경로·게이트. 실제 컨트롤러는 서비스가 필요해 대역으로 필터 체인과 메서드 보안만 확인한다.
        @PreAuthorize("hasRole('STUDENT')")
        @PostMapping("/chatbot/sessions")
        fun createChatbotSession(): ResponseEntity<String> = ResponseEntity.ok("created")

        @PreAuthorize("hasRole('STUDENT')")
        @GetMapping("/chatbot/sessions/active")
        fun getActiveChatbotSession(): ResponseEntity<String> = ResponseEntity.ok("active")

        // ParcelController·UserController와 같은 경로·게이트. 키오스크 허용 목록이 필터 단계에서 통과·차단하는지만 본다.
        @PreAuthorize("hasAnyAuthority('ADMIN_KIOSK', 'ADMIN_STAFF')")
        @PatchMapping("/parcel/kiosk/scan")
        fun scanAtKiosk(): ResponseEntity<String> = ResponseEntity.ok("scanned")

        @GetMapping("/api/users/me")
        fun me(): ResponseEntity<String> = ResponseEntity.ok("me")

        @DeleteMapping("/api/users/me")
        fun withdraw(): ResponseEntity<Void> = ResponseEntity.noContent().build()
    }

    // 키오스크 기록 API는 대역 대신 실제 KioskAlertController를 띄운다. 게이트 식이 바뀌면 이 테스트가 바로 깨지게 하려는 것이다. 서비스만 목으로 둔다.
    @Configuration
    @EnableWebMvc
    @Import(
        SecurityConfig::class,
        StubController::class,
        KioskAlertController::class,
        KioskSessionController::class,
        ParcelDelegateController::class,
        AdminLocalAccountController::class,
    )
    class TestConfig {
        @Bean
        fun kioskAlertService(): KioskAlertService = mock(KioskAlertService::class.java)

        @Bean
        fun kioskSessionService(): KioskSessionService = mock(KioskSessionService::class.java)

        // Kotlin의 non-null 파라미터와 any()가 충돌하므로 매처 대신 기본 Answer로 빈 검색 결과를 돌려준다. reset 뒤에도 유지된다.
        @Bean
        fun parcelDelegateService(): ParcelDelegateService = mock(ParcelDelegateService::class.java) { invocation ->
            if (invocation.method.name == "searchCandidates") ParcelDelegateCandidateListResponse(candidates = emptyList()) else null
        }

        @Bean
        fun adminLocalAccountService(): AdminLocalAccountService = mock(AdminLocalAccountService::class.java) { invocation ->
            if (invocation.method.name == "search") AdminLocalAccountListResponse(accounts = emptyList()) else null
        }

        @Bean
        fun customOAuth2UserService(): CustomOAuth2UserService = mock(CustomOAuth2UserService::class.java)

        @Bean
        fun oAuth2AuthenticationSuccessHandler(): OAuth2AuthenticationSuccessHandler = mock(OAuth2AuthenticationSuccessHandler::class.java)

        @Bean
        fun oAuth2AuthenticationFailureHandler(): OAuth2AuthenticationFailureHandler = mock(OAuth2AuthenticationFailureHandler::class.java)

        @Bean
        fun jwtTokenProvider(): JwtTokenProvider = JwtTokenProvider(SECRET, 60_000L)

        @Bean
        fun userRepository(): UserRepository = mock(UserRepository::class.java)

        @Bean
        fun appleClientSecretGenerator(): AppleClientSecretGenerator = AppleClientSecretGenerator(AppleOAuth2Properties())

        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()

        @Bean
        fun corsAllowedOrigins(): CorsAllowedOrigins = CorsAllowedOrigins("$ALLOWED_ORIGIN,http://localhost:3001")

        // 운영처럼 등록이 둘이면 oauth2Login 기본 진입점은 /login 이다. 진입점을 따로 지정했으므로 그래도 401이 나와야 한다.
        @Bean
        fun clientRegistrationRepository(): ClientRegistrationRepository = InMemoryClientRegistrationRepository(
            CommonOAuth2Provider.GOOGLE.getBuilder("google").clientId("id").clientSecret("secret").build(),
            CommonOAuth2Provider.GOOGLE.getBuilder("datagsm").clientId("id").clientSecret("secret").build(),
        )
    }

    companion object {
        private const val SECRET = "test-secret-test-secret-test-secret-123456"
        private const val USER_ID = 1L
        private const val STUDENT_ID = 10L
        private const val TEACHER_ID = 11L
        private const val ADMIN_ID = 12L
        private const val DRIVER_ADMIN_ID = 13L
        private const val UNTYPED_ADMIN_ID = 14L
        private const val COUNCIL_STUDENT_ID = 15L
        private const val DEMOTED_TEACHER_ID = 16L
        private const val KIOSK_ADMIN_ID = 17L
        private const val ALLOWED_ORIGIN = "http://localhost:3000"
        private const val KIOSK_ALERTS = "/parcel/kiosk/alerts"
        private const val KIOSK_ALERT_IMAGE = "/parcel/kiosk/alerts/1/image"
        private const val KIOSK_SESSION = "/parcel/kiosk/session"
        private const val DELEGATE_CANDIDATES = "/parcel/delegate/candidates"
        private const val LOCAL_ACCOUNTS = "/admin/local-accounts"
        private val JPEG_BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    }
}
