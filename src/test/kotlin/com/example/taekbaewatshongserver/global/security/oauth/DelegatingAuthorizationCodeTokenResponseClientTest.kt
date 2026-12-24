package com.example.taekbaewatshongserver.global.security.oauth

import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.security.oauth2.client.OAuth2ClientProperties
import org.springframework.boot.autoconfigure.security.oauth2.client.OAuth2ClientPropertiesMapper
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.security.oauth2.core.OAuth2AccessToken
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DelegatingAuthorizationCodeTokenResponseClientTest {

    private val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val received = mutableListOf<OAuth2AuthorizationCodeGrantRequest>()
    private var refreshToken: String? = null
    private val fakeDefaultClient = OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> { request ->
        received += request
        OAuth2AccessTokenResponse.withToken("access")
            .tokenType(OAuth2AccessToken.TokenType.BEARER)
            .refreshToken(refreshToken)
            .additionalParameters(mapOf("id_token" to "id-token"))
            .build()
    }
    private val client = DelegatingAuthorizationCodeTokenResponseClient(
        appleClientSecretGenerator = AppleClientSecretGenerator(
            AppleOAuth2Properties("TEAM", "KEY", AppleClientSecretGeneratorTest.pem(keyPair, "\n")),
        ),
        defaultClient = fakeDefaultClient,
        dataGsmClient = { error("DataGSM 클라이언트를 타면 안 된다") },
    )

    // application.yml의 apple registration과 같은 설정을 Spring Boot 매퍼로 만들어, client-secret을 생략해도 client_secret_post가 유지되는지 함께 확인한다.
    private val appleRegistration: ClientRegistration = OAuth2ClientPropertiesMapper(
        OAuth2ClientProperties().apply {
            registration["apple"] = OAuth2ClientProperties.Registration().apply {
                clientId = "kr.void.taekbae.admin"
                clientAuthenticationMethod = "client_secret_post"
                authorizationGrantType = "authorization_code"
                redirectUri = "{baseUrl}/login/oauth2/code/{registrationId}"
                scope = setOf("name", "email")
            }
            provider["apple"] = OAuth2ClientProperties.Provider().apply {
                authorizationUri = "https://appleid.apple.com/auth/authorize"
                tokenUri = "https://appleid.apple.com/auth/token"
                jwkSetUri = "https://appleid.apple.com/auth/keys"
                userNameAttribute = "sub"
            }
        },
    ).asClientRegistrations().getValue("apple")

    @Test
    fun `yml 설정대로 만든 apple registration은 client-secret이 없어도 client_secret_post다`() {
        assertEquals(ClientAuthenticationMethod.CLIENT_SECRET_POST, appleRegistration.clientAuthenticationMethod)
        assertEquals("", appleRegistration.clientSecret)
    }

    @Test
    fun `Apple 토큰 요청은 요청마다 서명한 client_secret을 끼워 기본 클라이언트로 보낸다`() {
        val original = grantRequest(appleRegistration)

        client.getTokenResponse(original)

        val sent = received.single()
        assertEquals("kr.void.taekbae.admin", sent.clientRegistration.clientId)
        assertEquals(ClientAuthenticationMethod.CLIENT_SECRET_POST, sent.clientRegistration.clientAuthenticationMethod)
        assertSame(original.authorizationExchange, sent.authorizationExchange)
        val claims = Jwts.parser().verifyWith(keyPair.public).build().parseSignedClaims(sent.clientRegistration.clientSecret).payload
        assertEquals("kr.void.taekbae.admin", claims.subject)
        assertEquals("TEAM", claims.issuer)
    }

    @Test
    fun `Apple refresh token은 사용자 정보 단계로 넘기려고 additionalParameters에 싣는다`() {
        refreshToken = "apple-refresh"

        val response = client.getTokenResponse(grantRequest(appleRegistration))

        assertEquals("apple-refresh", response.additionalParameters[DelegatingAuthorizationCodeTokenResponseClient.APPLE_REFRESH_TOKEN_PARAMETER])
        assertEquals("id-token", response.additionalParameters["id_token"])
        assertEquals("apple-refresh", response.refreshToken?.tokenValue)
        assertEquals("access", response.accessToken.tokenValue)
    }

    @Test
    fun `Apple이 refresh token을 주지 않으면 응답을 그대로 둔다`() {
        val response = client.getTokenResponse(grantRequest(appleRegistration))

        assertNull(response.additionalParameters[DelegatingAuthorizationCodeTokenResponseClient.APPLE_REFRESH_TOKEN_PARAMETER])
    }

    @Test
    fun `Google 토큰 요청은 바꾸지 않고 기본 클라이언트로 보낸다`() {
        val google = ClientRegistration.withClientRegistration(appleRegistration)
            .registrationId("google")
            .clientSecret("google-secret")
            .build()
        val original = grantRequest(google)

        client.getTokenResponse(original)

        assertSame(original, received.single())
    }

    private fun grantRequest(registration: ClientRegistration): OAuth2AuthorizationCodeGrantRequest {
        val authorizationRequest = OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri(registration.providerDetails.authorizationUri)
            .clientId(registration.clientId)
            .redirectUri("https://api.example.com/login/oauth2/code/${registration.registrationId}")
            .state("state")
            .build()
        val authorizationResponse = OAuth2AuthorizationResponse.success("code")
            .redirectUri("https://api.example.com/login/oauth2/code/${registration.registrationId}")
            .state("state")
            .build()
        return OAuth2AuthorizationCodeGrantRequest(registration, OAuth2AuthorizationExchange(authorizationRequest, authorizationResponse))
    }
}
