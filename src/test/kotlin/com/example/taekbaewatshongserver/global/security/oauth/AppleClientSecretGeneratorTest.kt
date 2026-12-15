package com.example.taekbaewatshongserver.global.security.oauth

import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppleClientSecretGeneratorTest {

    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    @Test
    fun `client_secret은 ES256으로 서명되고 Apple이 요구하는 헤더와 claim을 가진다`() {
        val generator = AppleClientSecretGenerator(AppleOAuth2Properties(TEAM_ID, KEY_ID, pem(keyPair, lineSeparator = "\n")))
        val before = Instant.now().epochSecond

        val secret = generator.generate(CLIENT_ID)

        val jws = Jwts.parser().verifyWith(keyPair.public).build().parseSignedClaims(secret)
        assertEquals("ES256", jws.header.algorithm)
        assertEquals(KEY_ID, jws.header.keyId)
        assertEquals(TEAM_ID, jws.payload.issuer)
        assertEquals(CLIENT_ID, jws.payload.subject)
        assertEquals(setOf("https://appleid.apple.com"), jws.payload.audience)
        val issuedAt = jws.payload.issuedAt.toInstant().epochSecond
        assertTrue(issuedAt in (before - 1)..(Instant.now().epochSecond))
        assertEquals(300L, jws.payload.expiration.toInstant().epochSecond - issuedAt)
    }

    @Test
    fun `aud는 배열이 아니라 문자열 하나로 들어간다`() {
        val generator = AppleClientSecretGenerator(AppleOAuth2Properties(TEAM_ID, KEY_ID, pem(keyPair, lineSeparator = "\n")))

        val payloadJson = String(Base64.getUrlDecoder().decode(generator.generate(CLIENT_ID).split(".")[1]))

        assertTrue(payloadJson.contains("\"aud\":\"https://appleid.apple.com\""), payloadJson)
    }

    @Test
    fun `환경 변수에 줄바꿈 대신 문자 그대로의 역슬래시 n이 들어와도 개인키를 읽는다`() {
        val generator = AppleClientSecretGenerator(AppleOAuth2Properties(TEAM_ID, KEY_ID, pem(keyPair, lineSeparator = "\\n")))

        val secret = generator.generate(CLIENT_ID)

        Jwts.parser().verifyWith(keyPair.public).build().parseSignedClaims(secret)
    }

    @Test
    fun `개인키 형식이 틀리면 내부 메시지 없이 OAuth2 인증 예외로 바꾼다`() {
        val generator = AppleClientSecretGenerator(AppleOAuth2Properties(TEAM_ID, KEY_ID, "not-a-key"))

        val exception = assertFailsWith<OAuth2AuthenticationException> { generator.generate(CLIENT_ID) }

        assertEquals("invalid_client_secret", exception.error.errorCode)
        assertEquals("Apple 로그인 설정을 확인하지 못했습니다", exception.message)
    }

    companion object {
        private const val TEAM_ID = "TEAM123456"
        private const val KEY_ID = "KEY1234567"
        private const val CLIENT_ID = "kr.void.taekbae.admin"

        fun pem(keyPair: KeyPair, lineSeparator: String): String {
            val body = Base64.getEncoder().encodeToString(keyPair.private.encoded).chunked(64).joinToString(lineSeparator)
            return "-----BEGIN PRIVATE KEY-----$lineSeparator$body$lineSeparator-----END PRIVATE KEY-----"
        }
    }
}
