package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleOAuth2UserInfoTest {

    @Test
    fun `email_verified가 boolean true면 인증된 이메일로 본다`() {
        assertDoesNotThrow { userInfo(emailVerified = true).requireVerifiedEmail() }
    }

    @Test
    fun `email_verified가 문자열 true여도 인증된 이메일로 본다`() {
        assertTrue(userInfo(emailVerified = "true").emailVerified)
        assertDoesNotThrow { userInfo(emailVerified = "true").requireVerifiedEmail() }
    }

    @Test
    fun `email_verified가 false이거나 없으면 unverified_email로 거절한다`() {
        listOf<Any?>(false, "false", null).forEach { value ->
            val exception = assertFailsWith<OAuth2AuthenticationException> { userInfo(emailVerified = value).requireVerifiedEmail() }
            assertEquals("unverified_email", exception.error.errorCode)
        }
    }

    @Test
    fun `email이 없으면 인증 여부보다 먼저 missing_attribute로 거절한다`() {
        val info = AppleOAuth2UserInfo(mapOf("sub" to "apple-sub", "email_verified" to false), null)

        val exception = assertFailsWith<OAuth2AuthenticationException> { info.requireVerifiedEmail() }

        assertEquals("missing_attribute", exception.error.errorCode)
        assertEquals("Apple 계정에서 'email' 정보를 가져오지 못했습니다", exception.message)
    }

    @Test
    fun `이름이 없으면 이메일 앞부분을 쓰고 hasKnownName은 false다`() {
        val info = userInfo(name = null)

        assertEquals("admin", info.name)
        assertFalse(info.hasKnownName)
        assertEquals("apple-sub", info.id)
    }

    @Test
    fun `이름이 없고 relay 이메일이면 무작위 문자열 대신 관리자로 쓴다`() {
        val info = AppleOAuth2UserInfo(mapOf("sub" to "apple-sub", "email" to "x7k2p9@privaterelay.appleid.com"), null)

        assertEquals("관리자", info.name)
        assertFalse(info.hasKnownName)
    }

    @Test
    fun `한글 이름은 성과 이름을 붙여 쓴다`() {
        assertEquals("홍길동", AppleOAuth2UserInfo.parseName("""{"name":{"firstName":"길동","lastName":"홍"},"email":"a@b.c"}"""))
    }

    @Test
    fun `한글이 아닌 이름은 성 이름 순서로 공백을 두고 잇는다`() {
        assertEquals("Doe John", AppleOAuth2UserInfo.parseName("""{"name":{"firstName":"John","lastName":"Doe"}}"""))
    }

    @Test
    fun `이름 한쪽만 있으면 있는 쪽만 쓴다`() {
        assertEquals("길동", AppleOAuth2UserInfo.parseName("""{"name":{"firstName":" 길동 ","lastName":""}}"""))
    }

    @Test
    fun `user 파라미터가 없거나 형식이 틀리거나 이름이 비어 있으면 이름 없음으로 본다`() {
        assertNull(AppleOAuth2UserInfo.parseName(null))
        assertNull(AppleOAuth2UserInfo.parseName(""))
        assertNull(AppleOAuth2UserInfo.parseName("{not json"))
        assertNull(AppleOAuth2UserInfo.parseName("""{"email":"a@b.c"}"""))
        assertNull(AppleOAuth2UserInfo.parseName("""{"name":{"firstName":" ","lastName":null}}"""))
    }

    private fun userInfo(emailVerified: Any? = true, name: String? = "홍길동"): AppleOAuth2UserInfo {
        val claims = mutableMapOf<String, Any>("sub" to "apple-sub", "email" to "admin@icloud.com")
        if (emailVerified != null) claims["email_verified"] = emailVerified
        return AppleOAuth2UserInfo(claims, name)
    }
}
