package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleAuthorizationRequestResolverTest {

    private val resolver = AppleAuthorizationRequestResolver(
        InMemoryClientRegistrationRepository(
            CommonOAuth2Provider.GOOGLE.getBuilder("google").clientId("google-id").clientSecret("secret").build(),
            ClientRegistration.withRegistrationId("apple")
                .clientId("kr.void.taekbae.admin")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("name", "email")
                .authorizationUri("https://appleid.apple.com/auth/authorize")
                .tokenUri("https://appleid.apple.com/auth/token")
                .userNameAttributeName("sub")
                .build(),
        ),
    )

    @Test
    fun `Apple 인가 요청에는 response_mode=form_post가 붙는다`() {
        val authorizationRequest = assertNotNull(resolver.resolve(request("/oauth2/authorization/apple")))

        assertEquals("form_post", authorizationRequest.additionalParameters["response_mode"])
        assertTrue(authorizationRequest.authorizationRequestUri.contains("response_mode=form_post"), authorizationRequest.authorizationRequestUri)
        assertTrue(authorizationRequest.authorizationRequestUri.contains("scope=name%20email"), authorizationRequest.authorizationRequestUri)
        // client_secret_post이므로 PKCE(공개 클라이언트용)는 붙지 않는다.
        assertFalse(authorizationRequest.additionalParameters.containsKey("code_challenge"))
    }

    @Test
    fun `Google 인가 요청에는 response_mode를 붙이지 않는다`() {
        val authorizationRequest = assertNotNull(resolver.resolve(request("/oauth2/authorization/google")))

        assertFalse(authorizationRequest.additionalParameters.containsKey("response_mode"))
        assertFalse(authorizationRequest.authorizationRequestUri.contains("response_mode"))
    }

    @Test
    fun `인가 시작 경로가 아니면 아무것도 만들지 않는다`() {
        assertNull(resolver.resolve(request("/auth/admin/login")))
    }

    private fun request(uri: String) = MockHttpServletRequest("GET", uri).apply { servletPath = uri }
}
