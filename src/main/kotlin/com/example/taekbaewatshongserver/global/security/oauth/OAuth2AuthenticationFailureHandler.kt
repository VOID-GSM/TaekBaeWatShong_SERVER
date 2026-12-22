package com.example.taekbaewatshongserver.global.security.oauth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthorizationException
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler
import org.springframework.stereotype.Component
import org.springframework.web.util.UriComponentsBuilder

@Component
class OAuth2AuthenticationFailureHandler(
    @Value("\${app.oauth2.redirect-uri}") private val clientRedirectUri: String,
    @Value("\${app.oauth2.admin-redirect-uri}") private val adminRedirectUri: String,
) : SimpleUrlAuthenticationFailureHandler() {

    override fun onAuthenticationFailure(
        request: HttpServletRequest,
        response: HttpServletResponse,
        exception: AuthenticationException,
    ) {
        // 콜백의 ?error=나 토큰 응답 오류는 Spring이 OAuth2AuthorizationException을 원인으로 감싸 던진다.
        // 이때 코드와 설명은 제공자나 요청자가 정한 값이라, 목록에 있는 코드와 같아도 메시지를 넘기지 않는다.
        val errorCode = (exception as? OAuth2AuthenticationException)
            ?.takeIf { it.cause !is OAuth2AuthorizationException }
            ?.error?.errorCode
            ?.takeIf { it in USER_FACING_ERROR_CODES }
        // 원래 메시지에는 제공자 응답 본문 등 내부 정보가 들어 있을 수 있어 로그에만 남긴다.
        log.warn("[소셜 로그인 실패] errorCode: {}", errorCode ?: FALLBACK_ERROR_CODE, exception)

        val session = request.getSession(false)
        val loginType = session?.getAttribute(AuthController.LOGIN_TYPE_SESSION_KEY) as String?
        val redirectUri = if (loginType == AuthController.LoginType.ADMIN.name) adminRedirectUri else clientRedirectUri

        // 남은 값이 다음 로그인 시도에 섞이지 않도록, 리다이렉트 주소를 정한 뒤 모두 지운다.
        session?.apply {
            removeAttribute(AuthController.LOGIN_TYPE_SESSION_KEY)
            removeAttribute(AuthController.SIGNUP_ROLE_SESSION_KEY)
            removeAttribute(AuthController.ADMIN_INVITE_CODE_SESSION_KEY)
        }

        // 한글·중괄호가 인코딩되지 않으면 Tomcat이 Location 헤더를 버려 앱이 흰 화면에 멈춘다.
        // encode().build()는 템플릿 인코딩이라 중괄호를 URI 변수로 보고 남기므로 build().encode() 순서를 지킨다.
        val targetUrl = UriComponentsBuilder.fromUriString(redirectUri)
            .queryParam("error", errorCode?.let { exception.localizedMessage } ?: FALLBACK_ERROR_MESSAGE)
            .queryParam("errorCode", errorCode ?: FALLBACK_ERROR_CODE)
            .build()
            .encode()
            .toUriString()

        redirectStrategy.sendRedirect(request, response, targetUrl)
    }

    companion object {
        private val log = LoggerFactory.getLogger(OAuth2AuthenticationFailureHandler::class.java)

        const val FALLBACK_ERROR_CODE = "oauth_failed"
        const val FALLBACK_ERROR_MESSAGE = "로그인에 실패했습니다. 잠시 후 다시 시도해주세요"

        // 우리 코드가 사용자 안내 문구를 넣어 던지는 오류 코드만 메시지를 그대로 앱에 넘긴다.
        // invalid_token_response는 Spring의 토큰 요청 클라이언트도 제공자 응답 본문을 담아 쓰므로 넣지 않는다.
        // invalid_id_token은 Spring OIDC 검증도 쓰는 코드라, scope에 openid를 넣게 되면 이 목록에서 빼거나 코드 이름을 바꾼다.
        val USER_FACING_ERROR_CODES = setOf(
            "invalid_client_secret",
            "invalid_id_token",
            "unverified_email",
            "missing_attribute",
            "user_info_error",
            "login_type_required",
            "apple_admin_only",
            "invalid_invite_code",
            "not_admin",
            "local_account",
            "unsupported_object_type",
            "role_mismatch",
            "role_required",
            "inactive_account",
        )
    }
}
