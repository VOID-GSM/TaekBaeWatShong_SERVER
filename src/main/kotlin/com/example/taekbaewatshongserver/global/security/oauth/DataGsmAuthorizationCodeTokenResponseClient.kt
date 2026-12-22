package com.example.taekbaewatshongserver.global.security.oauth

import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthorizationException
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestTemplate

class DataGsmAuthorizationCodeTokenResponseClient(
    private val restTemplate: RestTemplate = defaultRestTemplate(),
) : OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> {

    override fun getTokenResponse(authorizationGrantRequest: OAuth2AuthorizationCodeGrantRequest): OAuth2AccessTokenResponse {
        val clientRegistration = authorizationGrantRequest.clientRegistration
        val body = mapOf(
            "grant_type" to "authorization_code",
            "code" to authorizationGrantRequest.authorizationExchange.authorizationResponse.code,
            "client_id" to clientRegistration.clientId,
            "client_secret" to clientRegistration.clientSecret,
            "redirect_uri" to authorizationGrantRequest.authorizationExchange.authorizationRequest.redirectUri,
        )
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            accept = listOf(MediaType.APPLICATION_JSON)
        }

        // 연결 시간 초과 같은 RestClientException은 AuthenticationException이 아니라 실패 핸들러를 거치지 못하고 500이 된다.
        // Spring 기본 클라이언트(DefaultAuthorizationCodeTokenResponseClient)와 같이 OAuth2AuthorizationException으로 감싼다.
        val response = try {
            restTemplate.exchange(
                clientRegistration.providerDetails.tokenUri,
                HttpMethod.POST,
                HttpEntity(body, headers),
                OAuth2AccessTokenResponse::class.java,
            )
        } catch (ex: RestClientException) {
            val error = OAuth2Error(
                INVALID_TOKEN_RESPONSE_ERROR_CODE,
                "An error occurred while attempting to retrieve the OAuth 2.0 Access Token Response: ${ex.message}",
                null,
            )
            throw OAuth2AuthorizationException(error, ex)
        }

        return response.body ?: throw OAuth2AuthenticationException(
            OAuth2Error(INVALID_TOKEN_RESPONSE_ERROR_CODE),
            "DataGSM 토큰 응답을 파싱하지 못했습니다",
        )
    }

    companion object {
        private const val INVALID_TOKEN_RESPONSE_ERROR_CODE = "invalid_token_response"

        internal fun defaultRestTemplate() = RestTemplate(
            listOf(
                OAuth2AccessTokenResponseHttpMessageConverter(),
                MappingJackson2HttpMessageConverter(),
            ),
        ).apply {
            errorHandler = OAuth2ErrorResponseErrorHandler()
        }
    }
}
