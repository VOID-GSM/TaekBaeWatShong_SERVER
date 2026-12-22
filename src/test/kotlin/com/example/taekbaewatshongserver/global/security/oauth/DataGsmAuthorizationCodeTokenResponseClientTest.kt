package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationProvider
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthorizationException
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.util.UriComponentsBuilder
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DataGsmAuthorizationCodeTokenResponseClientTest {

    // 운영과 같은 메시지 컨버터·오류 핸들러를 쓰는 RestTemplate에 가짜 서버를 붙인다.
    private val restTemplate = DataGsmAuthorizationCodeTokenResponseClient.defaultRestTemplate()
    private val server = MockRestServiceServer.bindTo(restTemplate).build()
    private val client = DataGsmAuthorizationCodeTokenResponseClient(restTemplate)

    private val registration = ClientRegistration.withRegistrationId(AuthController.PROVIDER_DATAGSM)
        .clientId("datagsm-client")
        .clientSecret("datagsm-secret")
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .redirectUri(REDIRECT_URI)
        .scope("datagsm:self_read")
        .authorizationUri("https://oauth.authorization.datagsm.kr/v1/oauth/authorize")
        .tokenUri(TOKEN_URI)
        .userInfoUri("https://oauth.resource.datagsm.kr/userinfo")
        .userNameAttributeName("id")
        .build()

    @Test
    fun `토큰 요청에서 ResourceAccessException이 나면 invalid_token_response OAuth2AuthorizationException으로 바뀐다`() {
        server.expect(requestTo(TOKEN_URI)).andExpect(method(HttpMethod.POST))
            .andRespond(withException(SocketTimeoutException("connect timed out internal-host:443")))

        val exception = assertFailsWith<OAuth2AuthorizationException> { client.getTokenResponse(grantRequest()) }

        assertEquals("invalid_token_response", exception.error.errorCode)
        assertIs<ResourceAccessException>(exception.cause)
        server.verify()
    }

    @Test
    fun `토큰 서버가 400 OAuth2 오류로 답하면 제공자 오류 코드를 그대로 담은 OAuth2AuthorizationException이 난다`() {
        server.expect(requestTo(TOKEN_URI)).andRespond(
            withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("""{"error":"invalid_grant","error_description":"code expired"}"""),
        )

        val exception = assertFailsWith<OAuth2AuthorizationException> { client.getTokenResponse(grantRequest()) }

        assertEquals("invalid_grant", exception.error.errorCode)
        assertNull(exception.cause)
    }

    @Test
    fun `토큰 응답 본문이 비어 있으면 invalid_token_response OAuth2AuthenticationException이 난다`() {
        server.expect(requestTo(TOKEN_URI)).andRespond(withSuccess())

        val exception = assertFailsWith<OAuth2AuthenticationException> { client.getTokenResponse(grantRequest()) }

        assertEquals("invalid_token_response", exception.error.errorCode)
    }

    @Test
    fun `토큰 서버 연결 실패는 로그인 실패 핸들러를 거쳐 oauth_failed와 공통 문구로 리다이렉트된다`() {
        server.expect(requestTo(TOKEN_URI))
            .andRespond(withException(SocketTimeoutException("connect timed out internal-host:443")))
        val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val tokenResponseClient = DelegatingAuthorizationCodeTokenResponseClient(
            appleClientSecretGenerator = AppleClientSecretGenerator(
                AppleOAuth2Properties("TEAM", "KEY", AppleClientSecretGeneratorTest.pem(keyPair, "\n")),
            ),
            defaultClient = { error("기본 클라이언트를 타면 안 된다") },
            dataGsmClient = client,
        )
        val provider = OAuth2LoginAuthenticationProvider(tokenResponseClient) { error("사용자 정보 요청까지 가면 안 된다") }

        val failure = assertFailsWith<OAuth2AuthenticationException> {
            provider.authenticate(OAuth2LoginAuthenticationToken(registration, exchange()))
        }

        val request = MockHttpServletRequest().apply {
            session!!.setAttribute(AuthController.LOGIN_TYPE_SESSION_KEY, AuthController.LoginType.CLIENT.name)
        }
        val response = MockHttpServletResponse()
        OAuth2AuthenticationFailureHandler(
            clientRedirectUri = "taekbaewatshong://oauth2/redirect",
            adminRedirectUri = "taekbaewatshong-admin://oauth2/redirect",
        ).onAuthenticationFailure(request, response, failure)

        val location = assertNotNull(response.redirectedUrl)
        assert(location.startsWith("taekbaewatshong://oauth2/redirect?")) { location }
        assertFalse(location.contains("timed", ignoreCase = true), location)
        assertFalse(location.contains("internal-host"), location)
        assertEquals(OAuth2AuthenticationFailureHandler.FALLBACK_ERROR_MESSAGE, queryParam(location, "error"))
        assertEquals(OAuth2AuthenticationFailureHandler.FALLBACK_ERROR_CODE, queryParam(location, "errorCode"))
    }

    private fun grantRequest() = OAuth2AuthorizationCodeGrantRequest(registration, exchange())

    private fun exchange(): OAuth2AuthorizationExchange {
        val authorizationRequest = OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri(registration.providerDetails.authorizationUri)
            .clientId(registration.clientId)
            .redirectUri(REDIRECT_URI)
            .scopes(registration.scopes)
            .state("state")
            .build()
        val authorizationResponse = OAuth2AuthorizationResponse.success("code")
            .redirectUri(REDIRECT_URI)
            .state("state")
            .build()
        return OAuth2AuthorizationExchange(authorizationRequest, authorizationResponse)
    }

    private fun queryParam(location: String, name: String): String? = UriComponentsBuilder.fromUriString(location).build(true).queryParams.getFirst(name)
        ?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), Charsets.UTF_8) }

    companion object {
        private const val TOKEN_URI = "https://oauth.authorization.datagsm.kr/v1/oauth/token"
        private const val REDIRECT_URI = "https://api.example.com/login/oauth2/code/datagsm"
    }
}
