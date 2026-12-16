package com.example.taekbaewatshongserver.global.security.oauth

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Apple 로그인 client_secret(JWT) 서명에 쓰는 값. 개인키가 로그에 찍히지 않도록 data class로 만들지 않는다.
 */
@ConfigurationProperties("app.oauth2.apple")
class AppleOAuth2Properties(
    val teamId: String? = null,
    val keyId: String? = null,
    val privateKey: String? = null,
)
