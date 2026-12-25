package com.example.taekbaewatshongserver.global.security.oauth

import org.springframework.security.oauth2.client.endpoint.DefaultAuthorizationCodeTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest
import org.springframework.security.oauth2.client.registration.ClientRegistration
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse

class DelegatingAuthorizationCodeTokenResponseClient(
    private val appleClientSecretGenerator: AppleClientSecretGenerator,
    private val defaultClient: OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> =
        DefaultAuthorizationCodeTokenResponseClient(),
    private val dataGsmClient: OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> =
        DataGsmAuthorizationCodeTokenResponseClient(),
) : OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> {

    override fun getTokenResponse(authorizationGrantRequest: OAuth2AuthorizationCodeGrantRequest): OAuth2AccessTokenResponse = when (authorizationGrantRequest.clientRegistration.registrationId) {
        AuthController.PROVIDER_DATAGSM -> dataGsmClient.getTokenResponse(authorizationGrantRequest)
        AuthController.PROVIDER_APPLE -> withRefreshTokenParameter(defaultClient.getTokenResponse(withAppleClientSecret(authorizationGrantRequest)))
        else -> defaultClient.getTokenResponse(authorizationGrantRequest)
    }

    // OAuth2UserRequest에는 refresh token이 없고 additionalParameters만 넘어간다. 탈퇴 때 폐기하려면 저장해야 하므로 여기에 실어 CustomOAuth2UserService로 넘긴다.
    private fun withRefreshTokenParameter(response: OAuth2AccessTokenResponse): OAuth2AccessTokenResponse {
        val refreshToken = response.refreshToken?.tokenValue ?: return response
        return OAuth2AccessTokenResponse.withResponse(response)
            .additionalParameters(response.additionalParameters + (APPLE_REFRESH_TOKEN_PARAMETER to refreshToken))
            .build()
    }

    // Apple은 고정 secret이 없으므로 요청마다 서명한 JWT를 client_secret으로 끼운 registration으로 바꿔 보낸다.
    private fun withAppleClientSecret(request: OAuth2AuthorizationCodeGrantRequest): OAuth2AuthorizationCodeGrantRequest {
        val registration = request.clientRegistration
        val withSecret = ClientRegistration.withClientRegistration(registration)
            .clientSecret(appleClientSecretGenerator.generate(registration.clientId))
            .build()
        return OAuth2AuthorizationCodeGrantRequest(withSecret, request.authorizationExchange)
    }

    companion object {
        const val APPLE_REFRESH_TOKEN_PARAMETER = "apple_refresh_token"
    }
}
