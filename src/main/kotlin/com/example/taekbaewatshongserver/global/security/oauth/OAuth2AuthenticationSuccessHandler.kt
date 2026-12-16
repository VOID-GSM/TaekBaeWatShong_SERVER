package com.example.taekbaewatshongserver.global.security.oauth

import com.example.taekbaewatshongserver.domain.auth.service.RefreshTokenService
import com.example.taekbaewatshongserver.global.security.UserPrincipal
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler
import org.springframework.stereotype.Component
import org.springframework.web.util.UriComponentsBuilder

@Component
class OAuth2AuthenticationSuccessHandler(
    private val refreshTokenService: RefreshTokenService,
    private val oneTimeAuthCodeStore: OneTimeAuthCodeStore,
    @Value("\${app.oauth2.redirect-uri}") private val clientRedirectUri: String,
    @Value("\${app.oauth2.admin-redirect-uri}") private val adminRedirectUri: String,
) : SimpleUrlAuthenticationSuccessHandler() {

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication,
    ) {
        val principal = authentication.principal as UserPrincipal
        val tokens = refreshTokenService.issueOnLogin(principal.user)
        val code = oneTimeAuthCodeStore.issue(tokens)
        // 계정 권한이 아니라 로그인을 시작한 앱으로 돌려보낸다. 관리자 계정이 사용자 앱에서 로그인해도 사용자 앱으로 돌아가야 한다.
        val redirectUri = if (principal.loginType == AuthController.LoginType.ADMIN) adminRedirectUri else clientRedirectUri

        val targetUrl = UriComponentsBuilder.fromUriString(redirectUri)
            .queryParam("code", code)
            .build()
            .toUriString()

        clearAuthenticationAttributes(request)
        redirectStrategy.sendRedirect(request, response, targetUrl)
    }
}
