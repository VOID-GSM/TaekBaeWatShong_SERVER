package com.example.taekbaewatshongserver.global.security.oauth

import jakarta.annotation.PostConstruct
import org.springframework.boot.autoconfigure.security.oauth2.client.OAuth2ClientProperties
import org.springframework.stereotype.Component

/**
 * OAuth2 클라이언트 설정에 환경 변수가 주입되지 않은 채(`${...}` 그대로) 남아 있으면 기동을 막는다.
 * 그대로 두면 서버는 정상 기동되지만 로그인 시점에 provider가 invalid_client(401)로 거절한다.
 */
@Component
class OAuth2ClientRegistrationValidator(
    private val properties: OAuth2ClientProperties,
    private val appleProperties: AppleOAuth2Properties,
) {
    @PostConstruct
    fun validate() {
        val problems = properties.registration.flatMap { (registrationId, registration) ->
            if (registrationId == AuthController.PROVIDER_APPLE) {
                // Apple은 고정 client-secret 대신 팀 ID·키 ID·개인키로 요청마다 secret을 만든다.
                listOfNotNull(problemOf(registrationId, "client-id", registration.clientId)) + appleProblems()
            } else {
                listOfNotNull(
                    problemOf(registrationId, "client-id", registration.clientId),
                    problemOf(registrationId, "client-secret", registration.clientSecret),
                )
            }
        }
        check(problems.isEmpty()) {
            "OAuth2 클라이언트 설정에 환경 변수가 주입되지 않았습니다. 배포 환경 변수를 확인하세요: ${problems.joinToString()}"
        }
    }

    private fun appleProblems(): List<String> {
        val problems = listOfNotNull(
            problemOf(APPLE_PREFIX, "team-id", appleProperties.teamId),
            problemOf(APPLE_PREFIX, "key-id", appleProperties.keyId),
            // 개인키·암호화 키는 값이 로그에 남지 않도록 이름만 적는다.
            if (isMissing(appleProperties.privateKey)) "$APPLE_PREFIX.private-key" else null,
            if (isMissing(appleProperties.tokenEncryptionKey)) "$APPLE_PREFIX.token-encryption-key" else null,
        )
        if (problems.isNotEmpty()) return problems
        return listOfNotNull(
            try {
                AppleClientSecretGenerator.parsePrivateKey(appleProperties.privateKey!!)
                null
            } catch (e: Exception) {
                "$APPLE_PREFIX.private-key(EC PKCS#8 .p8 형식이 아님)"
            },
            try {
                AppleTokenCipher.parseKey(appleProperties.tokenEncryptionKey!!)
                null
            } catch (e: Exception) {
                "$APPLE_PREFIX.token-encryption-key(Base64로 인코딩한 32바이트가 아님)"
            },
        )
    }

    private fun problemOf(registrationId: String, key: String, value: String?): String? = if (isMissing(value)) "$registrationId.$key=$value" else null

    private fun isMissing(value: String?): Boolean = value.isNullOrBlank() || value.contains("\${")

    companion object {
        private const val APPLE_PREFIX = "app.oauth2.apple"
    }
}
