package com.example.taekbaewatshongserver.global.config

import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import com.example.taekbaewatshongserver.global.security.JsonAuthenticationEntryPoint
import com.example.taekbaewatshongserver.global.security.UserAuthorities
import com.example.taekbaewatshongserver.global.security.jwt.JwtAuthenticationFilter
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.example.taekbaewatshongserver.global.security.oauth.AppleAuthorizationRequestResolver
import com.example.taekbaewatshongserver.global.security.oauth.AppleClientSecretGenerator
import com.example.taekbaewatshongserver.global.security.oauth.CustomOAuth2UserService
import com.example.taekbaewatshongserver.global.security.oauth.DelegatingAuthorizationCodeTokenResponseClient
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationFailureHandler
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationSuccessHandler
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.authorization.AuthenticatedAuthorizationManager
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig(
    private val customOAuth2UserService: CustomOAuth2UserService,
    private val oAuth2AuthenticationSuccessHandler: OAuth2AuthenticationSuccessHandler,
    private val oAuth2AuthenticationFailureHandler: OAuth2AuthenticationFailureHandler,
    private val jwtTokenProvider: JwtTokenProvider,
    private val userRepository: UserRepository,
    private val corsAllowedOrigins: CorsAllowedOrigins,
    private val appleClientSecretGenerator: AppleClientSecretGenerator,
    private val objectMapper: ObjectMapper,
    private val adminBootstrap: AdminBootstrap,
) {

    @Bean
    fun filterChain(http: HttpSecurity, clientRegistrationRepository: ClientRegistrationRepository): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .cors { it.configurationSource(corsConfigurationSource()) }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests {
                it.requestMatchers(
                    "/",
                    "/auth/login",
                    "/auth/admin/login",
                    "/auth/token",
                    "/auth/refresh",
                    "/auth/logout",
                    "/auth/email/verification",
                    "/auth/email/verification/confirm",
                    "/auth/email/signup",
                    "/auth/email/login",
                    "/auth/email/admin/signup",
                    "/auth/email/admin/login",
                    "/oauth2/**",
                    "/login/**",
                    "/error",
                    "/ws-chat",
                    "/swagger-ui.html",
                    "/swagger-ui/**",
                    "/v3/api-docs/**",
                ).permitAll()
                // 키오스크 계정이 쓰는 API. 메서드 보안(@PreAuthorize)은 그대로 따로 건다.
                it.requestMatchers(HttpMethod.PATCH, "/parcel/kiosk/scan").authenticated()
                it.requestMatchers(HttpMethod.POST, "/parcel/kiosk/alerts").authenticated()
                it.requestMatchers(HttpMethod.DELETE, "/parcel/kiosk/session").authenticated()
                it.requestMatchers(HttpMethod.POST, "/parcel/kiosk/driver/scan").authenticated()
                it.requestMatchers(HttpMethod.PATCH, "/parcel/kiosk/arrive").authenticated()
                it.requestMatchers(HttpMethod.POST, "/parcel/kiosk/claimer/scan").authenticated()
                it.requestMatchers(HttpMethod.GET, "/parcel/kiosk/claimable").authenticated()
                it.requestMatchers(HttpMethod.PATCH, "/parcel/kiosk/claim").authenticated()
                it.requestMatchers(HttpMethod.GET, "/api/users/me").authenticated()
                it.anyRequest().access(authenticatedExceptKiosk())
            }
            .oauth2Login { oauth2 ->
                oauth2.authorizationEndpoint {
                    it.authorizationRequestResolver(AppleAuthorizationRequestResolver(clientRegistrationRepository))
                }
                oauth2.userInfoEndpoint { it.userService(customOAuth2UserService) }
                oauth2.tokenEndpoint {
                    it.accessTokenResponseClient(DelegatingAuthorizationCodeTokenResponseClient(appleClientSecretGenerator))
                }
                oauth2.successHandler(oAuth2AuthenticationSuccessHandler)
                oauth2.failureHandler(oAuth2AuthenticationFailureHandler)
            }
            // 지정하지 않으면 oauth2Login 기본 진입점이 쓰여 인증 실패가 302 /login 이 된다. 권한 부족(403)은 기본 처리 그대로 둔다.
            .exceptionHandling { it.authenticationEntryPoint(JsonAuthenticationEntryPoint(objectMapper)) }
            .addFilterBefore(
                JwtAuthenticationFilter(jwtTokenProvider, userRepository, adminBootstrap),
                UsernamePasswordAuthenticationFilter::class.java,
            )

        return http.build()
    }

    /**
     * 키오스크 계정은 기기에 토큰이 저장되므로, 유출돼도 위에서 따로 연 API 말고는 403이 나게 한다.
     * 로그인만 요구하는 API가 새로 생겨도 키오스크에는 자동으로 막힌다.
     */
    private fun authenticatedExceptKiosk(): AuthorizationManager<RequestAuthorizationContext> {
        val authenticated = AuthenticatedAuthorizationManager.authenticated<RequestAuthorizationContext>()
        return AuthorizationManager { authentication, context ->
            val decision = authenticated.check(authentication, context)
            if (decision?.isGranted != true) {
                decision
            } else {
                AuthorizationDecision(authentication.get().authorities.none { it.authority == UserAuthorities.KIOSK_ADMIN })
            }
        }
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    private fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration = CorsConfiguration().apply {
            allowedOriginPatterns = corsAllowedOrigins.values
            allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            allowedHeaders = listOf("*")
            allowCredentials = true
        }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }
}
