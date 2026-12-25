package com.example.taekbaewatshongserver.global.security.oauth

import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Apple refresh token을 DB에 저장하기 전에 AES-256-GCM으로 암호화한다. 저장 형식은 Base64(IV 12바이트 + 암호문·인증 태그)다.
 */
@Component
class AppleTokenCipher(
    properties: AppleOAuth2Properties,
) {
    // 설정 누락·형식 오류는 OAuth2ClientRegistrationValidator가 기동 시점에 막는다.
    private val key: SecretKey by lazy { parseKey(properties.tokenEncryptionKey.orEmpty()) }
    private val random = SecureRandom()

    fun encrypt(plain: String): String {
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
        return Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(encrypted: String): String {
        val bytes = Base64.getDecoder().decode(encrypted)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32

        fun parseKey(base64: String): SecretKey {
            val bytes = Base64.getDecoder().decode(base64.trim())
            require(bytes.size == KEY_BYTES) { "Apple 토큰 암호화 키는 32바이트여야 합니다" }
            return SecretKeySpec(bytes, "AES")
        }
    }
}
