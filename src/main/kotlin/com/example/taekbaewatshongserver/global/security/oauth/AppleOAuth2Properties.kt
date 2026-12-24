package com.example.taekbaewatshongserver.global.security.oauth

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Apple 로그인 client_secret(JWT) 서명과 Apple refresh token 암호화에 쓰는 값. 키가 로그에 찍히지 않도록 data class로 만들지 않는다.
 */
@ConfigurationProperties("app.oauth2.apple")
class AppleOAuth2Properties(
    val teamId: String? = null,
    val keyId: String? = null,
    val privateKey: String? = null,
    // 탈퇴 때 Apple 토큰을 폐기하려고 저장하는 refresh token의 AES-256 키(Base64 32바이트). 바꾸면 저장된 토큰을 못 읽는다.
    val tokenEncryptionKey: String? = null,
)
