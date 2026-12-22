package com.example.taekbaewatshongserver.global.security.oauth

import com.example.taekbaewatshongserver.domain.admin.service.AdminInviteCodeService
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.global.exception.AdminInviteCodeException
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.util.UriComponentsBuilder
import java.net.URLDecoder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuthControllerTest {

    private val adminInviteCodeService = mock(AdminInviteCodeService::class.java)
    private val controller = AuthController(
        oneTimeAuthCodeStore = mock(OneTimeAuthCodeStore::class.java),
        adminInviteCodeService = adminInviteCodeService,
        adminRedirectUri = "http://localhost:3001/oauth2/redirect",
    )

    @Test
    fun `일반 로그인에서 provider=apple은 400으로 거절하고 세션을 건드리지 않는다`() {
        val request = MockHttpServletRequest()
        val response = MockHttpServletResponse()

        val exception = assertFailsWith<ResponseStatusException> {
            controller.login(Role.STUDENT, "apple", request, response)
        }

        assertEquals(HttpStatus.BAD_REQUEST, exception.statusCode)
        assertEquals("provider는 google 또는 datagsm만 선택할 수 있습니다", exception.reason)
        assertNull(request.getSession(false)?.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY))
        assertNull(response.redirectedUrl)
    }

    @Test
    fun `관리자 로그인은 provider=apple을 받아 ADMIN 세션으로 Apple 인가 시작 주소로 보낸다`() {
        val request = MockHttpServletRequest()
        val response = MockHttpServletResponse()

        controller.adminLogin("Apple", null, request, response)

        assertEquals("/oauth2/authorization/apple", response.redirectedUrl)
        assertEquals(AuthController.LoginType.ADMIN.name, request.session!!.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY))
    }

    @Test
    fun `관리자 로그인 시작에서 초대 코드가 유효하지 않으면 사유와 invalid_invite_code 코드를 붙여 관리자 앱으로 보낸다`() {
        `when`(adminInviteCodeService.validate("K7Q2M9XA")).thenThrow(AdminInviteCodeException.Invalid())
        val response = MockHttpServletResponse()

        controller.adminLogin("google", "K7Q2M9XA", MockHttpServletRequest(), response)

        val params = UriComponentsBuilder.fromUriString(assertNotNull(response.redirectedUrl)).build(true).queryParams
        assertEquals(AdminInviteCodeException.Invalid().message, URLDecoder.decode(params.getFirst("error"), Charsets.UTF_8))
        assertEquals("invalid_invite_code", params.getFirst("errorCode"))
    }

    @Test
    fun `관리자 로그인에서 지원하지 않는 provider는 400이다`() {
        val exception = assertFailsWith<ResponseStatusException> {
            controller.adminLogin("kakao", null, MockHttpServletRequest(), MockHttpServletResponse())
        }

        assertEquals(HttpStatus.BAD_REQUEST, exception.statusCode)
        assertEquals("provider는 google, datagsm 또는 apple만 선택할 수 있습니다", exception.reason)
    }
}
