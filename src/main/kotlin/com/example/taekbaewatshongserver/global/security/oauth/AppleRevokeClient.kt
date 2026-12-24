package com.example.taekbaewatshongserver.global.security.oauth

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestOperations
import org.springframework.web.client.RestTemplate
import java.time.Duration

/**
 * Apple REST API로 사용자 토큰을 폐기한다(`POST https://appleid.apple.com/auth/revoke`).
 * https://developer.apple.com/documentation/signinwithapplerestapi/revoke_tokens
 */
@Component
class AppleRevokeClient internal constructor(
    private val clientRegistrationRepository: ClientRegistrationRepository,
    private val appleClientSecretGenerator: AppleClientSecretGenerator,
    private val restOperations: RestOperations,
) {
    @Autowired
    constructor(
        clientRegistrationRepository: ClientRegistrationRepository,
        appleClientSecretGenerator: AppleClientSecretGenerator,
    ) : this(clientRegistrationRepository, appleClientSecretGenerator, defaultRestTemplate())

    enum class Result {
        REVOKED, // 폐기됨
        ALREADY_INVALID, // Apple이 이미 쓸 수 없는 토큰으로 봄(만료·폐기·사용자가 직접 연결 해제). 다시 시도해도 같다.
        FAILED, // 네트워크·Apple 장애·설정 오류. 다시 시도한다.
    }

    fun revokeRefreshToken(refreshToken: String): Result = try {
        val clientId = requireNotNull(clientRegistrationRepository.findByRegistrationId(AuthController.PROVIDER_APPLE)) {
            "Apple OAuth2 registration이 없습니다"
        }.clientId
        val body = LinkedMultiValueMap<String, String>().apply {
            add("client_id", clientId)
            add("client_secret", appleClientSecretGenerator.generate(clientId))
            add("token", refreshToken)
            add("token_type_hint", "refresh_token")
        }
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_FORM_URLENCODED }
        restOperations.postForEntity(REVOKE_URI, HttpEntity(body, headers), String::class.java)
        Result.REVOKED
    } catch (e: HttpClientErrorException) {
        // 응답 본문은 {"error": "..."} 형태다. 토큰 값은 로그에 남기지 않는다.
        if (e.responseBodyAsString.contains(INVALID_GRANT)) {
            log.info("[Apple 토큰 폐기] Apple이 이미 쓸 수 없는 토큰으로 응답 | status: {}", e.statusCode.value())
            Result.ALREADY_INVALID
        } else {
            log.warn("[Apple 토큰 폐기 실패] status: {} | body: {}", e.statusCode.value(), e.responseBodyAsString.take(200))
            Result.FAILED
        }
    } catch (e: RestClientException) {
        log.warn("[Apple 토큰 폐기 실패] {}: {}", e.javaClass.simpleName, e.message)
        Result.FAILED
    } catch (e: RuntimeException) {
        // client_secret 생성 실패 등 설정 문제. 원인 메시지에 키 정보가 섞이지 않도록 예외 이름만 남긴다.
        log.warn("[Apple 토큰 폐기 실패] {}", e.javaClass.name)
        Result.FAILED
    }

    companion object {
        const val REVOKE_URI = "https://appleid.apple.com/auth/revoke"
        private const val INVALID_GRANT = "invalid_grant"
        private val log = LoggerFactory.getLogger(AppleRevokeClient::class.java)

        // 기본 RestTemplate은 타임아웃이 없어, Apple 응답이 늦으면 실행 스레드가 묶인다.
        private fun defaultRestTemplate() = RestTemplate(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(3))
                setReadTimeout(Duration.ofSeconds(10))
            },
        )
    }
}
