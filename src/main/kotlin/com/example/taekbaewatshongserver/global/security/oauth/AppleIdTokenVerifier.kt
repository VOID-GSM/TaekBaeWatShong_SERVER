package com.example.taekbaewatshongserver.global.security.oauth

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimNames
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.stereotype.Component
import org.springframework.web.client.RestTemplate
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Apple은 userinfo 엔드포인트가 없으므로, 토큰 응답의 id_token을 Apple 공개키(JWKS)·iss·aud·exp로 검증해 사용자 정보로 쓴다.
 */
@Component
class AppleIdTokenVerifier internal constructor(
    private val decoderFactory: (String) -> JwtDecoder,
) {
    @Autowired
    constructor() : this(::createDecoder)

    private val decoders = ConcurrentHashMap<String, JwtDecoder>()

    fun verify(idToken: String?, clientId: String): Map<String, Any> {
        if (idToken.isNullOrBlank()) {
            log.warn("Apple 토큰 응답에 id_token이 없습니다")
            throw invalidIdToken()
        }
        return try {
            decoders.computeIfAbsent(clientId, decoderFactory).decode(idToken).claims
        } catch (e: RuntimeException) {
            // 내부 예외 메시지는 리다이렉트 URL에 노출하지 않고 로그에만 남긴다.
            log.warn("Apple id_token 검증 실패: {}", e.message)
            throw invalidIdToken()
        }
    }

    private fun invalidIdToken() = OAuth2AuthenticationException(OAuth2Error("invalid_id_token"), "Apple 인증 정보를 확인하지 못했습니다")

    companion object {
        const val ISSUER = "https://appleid.apple.com"
        const val JWK_SET_URI = "https://appleid.apple.com/auth/keys"
        private val log = LoggerFactory.getLogger(AppleIdTokenVerifier::class.java)

        fun validatorFor(clientId: String): OAuth2TokenValidator<Jwt> = DelegatingOAuth2TokenValidator(
            JwtValidators.createDefaultWithIssuer(ISSUER),
            JwtClaimValidator<Collection<String>?>(JwtClaimNames.AUD) { audience -> audience != null && clientId in audience },
        )

        private fun createDecoder(clientId: String): JwtDecoder = NimbusJwtDecoder.withJwkSetUri(JWK_SET_URI)
            .restOperations(jwkSetRestTemplate())
            .build()
            .apply { setJwtValidator(validatorFor(clientId)) }

        // 기본 RestTemplate은 타임아웃이 없어, Apple 응답이 늦으면 로그인 요청 스레드가 묶인다.
        private fun jwkSetRestTemplate() = RestTemplate(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(3))
                setReadTimeout(Duration.ofSeconds(5))
            },
        )
    }
}
