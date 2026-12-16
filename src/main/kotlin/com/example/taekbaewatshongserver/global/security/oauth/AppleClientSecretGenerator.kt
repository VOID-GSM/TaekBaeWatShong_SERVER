package com.example.taekbaewatshongserver.global.security.oauth

import io.jsonwebtoken.Jwts
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.stereotype.Component
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Date

/**
 * Apple은 고정 client_secret이 없어서, 토큰 요청마다 .p8 개인키로 서명한 ES256 JWT를 만들어 client_secret으로 보낸다.
 */
@Component
@EnableConfigurationProperties(AppleOAuth2Properties::class)
class AppleClientSecretGenerator(
    private val properties: AppleOAuth2Properties,
) {
    // 설정 누락·형식 오류는 OAuth2ClientRegistrationValidator가 기동 시점에 막는다.
    private val privateKey: PrivateKey by lazy { parsePrivateKey(properties.privateKey.orEmpty()) }

    fun generate(clientId: String): String = try {
        val now = Instant.now()
        Jwts.builder()
            .header().keyId(properties.keyId).and()
            .issuer(properties.teamId)
            .subject(clientId)
            .audience().single(APPLE_AUDIENCE)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(VALIDITY)))
            .signWith(privateKey, Jwts.SIG.ES256)
            .compact()
    } catch (e: Exception) {
        // 원인 메시지는 실패 핸들러를 거쳐 리다이렉트 URL에 실리므로 로그에만 남긴다.
        log.error("Apple client_secret 생성 실패: {}", e.javaClass.name)
        throw OAuth2AuthenticationException(OAuth2Error("invalid_client_secret"), "Apple 로그인 설정을 확인하지 못했습니다")
    }

    companion object {
        const val APPLE_AUDIENCE = "https://appleid.apple.com"
        private val VALIDITY: Duration = Duration.ofMinutes(5)
        private val log = LoggerFactory.getLogger(AppleClientSecretGenerator::class.java)

        /**
         * Apple에서 받은 .p8(PKCS#8 PEM) 본문을 EC 개인키로 읽는다. 환경 변수에 줄바꿈 대신 `\n` 문자열이 들어와도 받아들인다.
         */
        fun parsePrivateKey(pem: String): PrivateKey {
            val base64 = pem
                .replace("\\n", "")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .filterNot { it.isWhitespace() }
            val der = Base64.getDecoder().decode(base64)
            return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der))
        }
    }
}
