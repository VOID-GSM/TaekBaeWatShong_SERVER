package com.example.taekbaewatshongserver.global.security.oauth

import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.http.client.MockClientHttpRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.oauth2.core.AuthorizationGrantType
import org.springframework.security.oauth2.core.ClientAuthenticationMethod
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestTemplate
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.assertEquals

class AppleRevokeClientTest {

    private val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val restTemplate = RestTemplate()
    private val server = MockRestServiceServer.bindTo(restTemplate).build()
    private val secretGenerator = AppleClientSecretGenerator(
        AppleOAuth2Properties("TEAM", "KEY", AppleClientSecretGeneratorTest.pem(keyPair, "\n")),
    )
    private val registrations = InMemoryClientRegistrationRepository(
        ClientRegistration.withRegistrationId(AuthController.PROVIDER_APPLE)
            .clientId("kr.void.taekbae.admin")
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://localhost/login/oauth2/code/apple")
            .authorizationUri("https://appleid.apple.com/auth/authorize")
            .tokenUri("https://appleid.apple.com/auth/token")
            .build(),
    )
    private val client = AppleRevokeClient(registrations, secretGenerator, restTemplate)

    @Test
    fun `client_id, 서명한 client_secret, refresh token을 form으로 보내고 200이면 폐기됨이다`() {
        server.expect(requestTo(AppleRevokeClient.REVOKE_URI))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
            .andExpect { request ->
                val form = (request as MockClientHttpRequest).bodyAsString
                    .split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), Charsets.UTF_8) }
                assertEquals("kr.void.taekbae.admin", form["client_id"])
                assertEquals("refresh-token", form["token"])
                assertEquals("refresh_token", form["token_type_hint"])
                val claims = Jwts.parser().verifyWith(keyPair.public).build().parseSignedClaims(form["client_secret"]).payload
                assertEquals("kr.void.taekbae.admin", claims.subject)
            }
            .andRespond(withSuccess())

        assertEquals(AppleRevokeClient.Result.REVOKED, client.revokeRefreshToken("refresh-token"))
        server.verify()
    }

    @Test
    fun `invalid_grant면 이미 쓸 수 없는 토큰으로 본다`() {
        server.expect(requestTo(AppleRevokeClient.REVOKE_URI))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""{"error":"invalid_grant"}"""))

        assertEquals(AppleRevokeClient.Result.ALREADY_INVALID, client.revokeRefreshToken("refresh-token"))
    }

    @Test
    fun `설정 오류(invalid_client)나 Apple 장애는 다시 시도할 실패다`() {
        server.expect(requestTo(AppleRevokeClient.REVOKE_URI))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""{"error":"invalid_client"}"""))
        server.expect(requestTo(AppleRevokeClient.REVOKE_URI)).andRespond(withServerError())

        assertEquals(AppleRevokeClient.Result.FAILED, client.revokeRefreshToken("refresh-token"))
        assertEquals(AppleRevokeClient.Result.FAILED, client.revokeRefreshToken("refresh-token"))
    }

    @Test
    fun `client_secret을 만들지 못하면 호출하지 않고 실패다`() {
        val broken = AppleRevokeClient(registrations, AppleClientSecretGenerator(AppleOAuth2Properties("TEAM", "KEY", "not-a-key")), restTemplate)

        assertEquals(AppleRevokeClient.Result.FAILED, broken.revokeRefreshToken("refresh-token"))
        server.verify()
    }
}
