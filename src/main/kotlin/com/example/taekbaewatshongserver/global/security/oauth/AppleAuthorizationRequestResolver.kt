package com.example.taekbaewatshongserver.global.security.oauth

import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames

/**
 * Apple은 name·email scope를 요청하면 `response_mode=form_post`를 요구한다. 다른 provider의 인가 요청은 그대로 둔다.
 */
class AppleAuthorizationRequestResolver(
    clientRegistrationRepository: ClientRegistrationRepository,
) : OAuth2AuthorizationRequestResolver {

    private val delegate = DefaultOAuth2AuthorizationRequestResolver(
        clientRegistrationRepository,
        OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI,
    ).apply {
        setAuthorizationRequestCustomizer { builder ->
            builder.attributes { attributes ->
                if (attributes[OAuth2ParameterNames.REGISTRATION_ID] == AuthController.PROVIDER_APPLE) {
                    builder.additionalParameters { it[RESPONSE_MODE] = FORM_POST }
                }
            }
        }
    }

    override fun resolve(request: HttpServletRequest): OAuth2AuthorizationRequest? = delegate.resolve(request)

    override fun resolve(request: HttpServletRequest, clientRegistrationId: String): OAuth2AuthorizationRequest? = delegate.resolve(request, clientRegistrationId)

    companion object {
        const val RESPONSE_MODE = "response_mode"
        const val FORM_POST = "form_post"
    }
}
