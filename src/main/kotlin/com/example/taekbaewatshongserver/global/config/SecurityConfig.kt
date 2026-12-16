package com.example.taekbaewatshongserver.global.config

import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.jwt.JwtAuthenticationFilter
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.example.taekbaewatshongserver.global.security.oauth.AppleAuthorizationRequestResolver
import com.example.taekbaewatshongserver.global.security.oauth.AppleClientSecretGenerator
import com.example.taekbaewatshongserver.global.security.oauth.CustomOAuth2UserService
import com.example.taekbaewatshongserver.global.security.oauth.DelegatingAuthorizationCodeTokenResponseClient
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationFailureHandler
import com.example.taekbaewatshongserver.global.security.oauth.OAuth2AuthenticationSuccessHandler
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.web.SecurityFilterChain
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
                it.anyRequest().authenticated()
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
            .addFilterBefore(
                JwtAuthenticationFilter(jwtTokenProvider, userRepository),
                UsernamePasswordAuthenticationFilter::class.java,
            )

        return http.build()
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
