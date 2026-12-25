package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Test
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class AppleTokenCipherTest {

    private fun cipher(key: ByteArray = ByteArray(32) { it.toByte() }) = AppleTokenCipher(
        AppleOAuth2Properties(tokenEncryptionKey = Base64.getEncoder().encodeToString(key)),
    )

    @Test
    fun `암호화한 값을 복호화하면 원래 토큰이고 평문은 저장 값에 드러나지 않는다`() {
        val cipher = cipher()

        val encrypted = cipher.encrypt("r.apple-refresh-token")

        assertFalse(encrypted.contains("apple-refresh-token"))
        assertEquals("r.apple-refresh-token", cipher.decrypt(encrypted))
    }

    @Test
    fun `같은 토큰도 암호화할 때마다 IV가 달라 다른 값이 된다`() {
        val cipher = cipher()

        assertNotEquals(cipher.encrypt("token"), cipher.encrypt("token"))
    }

    @Test
    fun `다른 키나 변조된 값은 복호화하지 못한다`() {
        val encrypted = cipher().encrypt("token")

        assertFailsWith<Exception> { cipher(ByteArray(32) { 7 }).decrypt(encrypted) }

        val tampered = Base64.getDecoder().decode(encrypted).also { it[it.lastIndex] = (it.last() + 1).toByte() }
        assertFailsWith<Exception> { cipher().decrypt(Base64.getEncoder().encodeToString(tampered)) }
    }

    @Test
    fun `키는 Base64 32바이트여야 한다`() {
        assertFailsWith<IllegalArgumentException> { AppleTokenCipher.parseKey(Base64.getEncoder().encodeToString(ByteArray(16))) }
        assertFailsWith<IllegalArgumentException> { AppleTokenCipher.parseKey("not base64!") }
    }
}
