package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.security.oauth2.client.OAuth2ClientProperties
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OAuth2ClientRegistrationValidatorTest {

    private val validPem = AppleClientSecretGeneratorTest.pem(
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair(),
        lineSeparator = "\n",
    )

    @Test
    fun `Apple은 client-secret 없이도 팀 ID·키 ID·개인키가 있으면 통과한다`() {
        assertDoesNotThrow { validator(AppleOAuth2Properties("TEAM", "KEY", validPem, VALID_KEY)).validate() }
    }

    @Test
    fun `Apple 팀 ID·키 ID·개인키가 주입되지 않았으면 기동을 막고 개인키 값은 메시지에 남기지 않는다`() {
        val exception = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("\${APPLE_TEAM_ID}", " ", "\${APPLE_PRIVATE_KEY}")).validate()
        }

        val message = exception.message.orEmpty()
        assertTrue(message.contains("app.oauth2.apple.team-id"), message)
        assertTrue(message.contains("app.oauth2.apple.key-id"), message)
        assertTrue(message.contains("app.oauth2.apple.private-key"), message)
        assertFalse(message.contains("apple.client-secret"), message)
    }

    @Test
    fun `Apple 개인키가 EC PKCS8 형식이 아니면 기동을 막는다`() {
        val exception = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("TEAM", "KEY", "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----", VALID_KEY)).validate()
        }

        assertTrue(exception.message.orEmpty().contains("app.oauth2.apple.private-key"))
        assertFalse(exception.message.orEmpty().contains("AAAA"))
    }

    @Test
    fun `Apple client-id가 주입되지 않았으면 기동을 막는다`() {
        val exception = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("TEAM", "KEY", validPem, VALID_KEY), appleClientId = "\${APPLE_CLIENT_ID}").validate()
        }

        assertTrue(exception.message.orEmpty().contains("apple.client-id"))
    }

    @Test
    fun `Apple 외 registration은 여전히 client-secret을 검사한다`() {
        val exception = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("TEAM", "KEY", validPem, VALID_KEY), googleSecret = "\${GOOGLE_CLIENT_SECRET}").validate()
        }

        assertTrue(exception.message.orEmpty().contains("google.client-secret"))
    }

    @Test
    fun `Apple 토큰 암호화 키가 없거나 32바이트가 아니면 기동을 막고 키 값은 메시지에 남기지 않는다`() {
        val missing = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("TEAM", "KEY", validPem, "\${APPLE_TOKEN_ENCRYPTION_KEY}")).validate()
        }
        assertTrue(missing.message.orEmpty().contains("app.oauth2.apple.token-encryption-key"))

        val shortKey = java.util.Base64.getEncoder().encodeToString(ByteArray(16))
        val invalid = assertFailsWith<IllegalStateException> {
            validator(AppleOAuth2Properties("TEAM", "KEY", validPem, shortKey)).validate()
        }
        assertTrue(invalid.message.orEmpty().contains("app.oauth2.apple.token-encryption-key"))
        assertFalse(invalid.message.orEmpty().contains(shortKey))
    }

    private fun validator(
        apple: AppleOAuth2Properties,
        appleClientId: String = "kr.void.taekbae.admin",
        googleSecret: String = "google-secret",
    ): OAuth2ClientRegistrationValidator {
        val properties = OAuth2ClientProperties()
        properties.registration["google"] = OAuth2ClientProperties.Registration().apply {
            clientId = "google-id"
            clientSecret = googleSecret
        }
        properties.registration["apple"] = OAuth2ClientProperties.Registration().apply {
            clientId = appleClientId
        }
        return OAuth2ClientRegistrationValidator(properties, apple)
    }

    companion object {
        val VALID_KEY: String = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
    }
}
