package com.example.taekbaewatshongserver.global.security.oauth

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2Error

/**
 * 검증된 Apple id_token claims와, 최초 인가 때만 콜백 `user` 파라미터로 오는 이름으로 만든 사용자 정보.
 */
class AppleOAuth2UserInfo(
    private val claims: Map<String, Any>,
    private val fullName: String?,
) : OAuth2UserInfo {
    override val id: String
        get() = requiredClaim("sub")

    override val email: String
        get() = requiredClaim("email")

    override val name: String
        get() = fullName ?: fallbackName()

    // Apple은 이름을 최초 인가 때 한 번만 준다. 그 뒤 로그인에서 기존 이름을 대체값으로 덮어쓰지 않기 위한 플래그
    val hasKnownName: Boolean
        get() = fullName != null

    // Apple id_token의 email_verified는 boolean일 수도, 문자열 "true"일 수도 있다.
    val emailVerified: Boolean
        get() = when (val value = claims["email_verified"]) {
            is Boolean -> value
            is String -> value.equals("true", ignoreCase = true)
            else -> false
        }

    fun requireVerifiedEmail() {
        email
        if (!emailVerified) {
            throw OAuth2AuthenticationException(OAuth2Error("unverified_email"), "Apple 계정 이메일이 인증되지 않았습니다")
        }
    }

    // 첫 인가가 거절되면 이름을 다시 받을 수 없다. relay 이메일 앞부분은 무작위 문자열이라 이름으로 쓰지 않는다.
    private fun fallbackName(): String {
        val address = email
        if (address.endsWith(PRIVATE_RELAY_DOMAIN, ignoreCase = true)) return DEFAULT_ADMIN_NAME
        return address.substringBefore("@").ifBlank { DEFAULT_ADMIN_NAME }
    }

    private fun requiredClaim(key: String): String = claims[key]?.toString()?.takeIf { it.isNotBlank() }
        ?: throw OAuth2AuthenticationException(
            OAuth2Error("missing_attribute"),
            "Apple 계정에서 '$key' 정보를 가져오지 못했습니다",
        )

    companion object {
        const val USER_PARAMETER = "user"
        private const val PRIVATE_RELAY_DOMAIN = "@privaterelay.appleid.com"
        private const val DEFAULT_ADMIN_NAME = "관리자"
        private val objectMapper = ObjectMapper()

        /**
         * `{"name":{"firstName":"길동","lastName":"홍"},"email":"..."}` 에서 이름을 만든다. 한글은 성+이름, 그 외는 `이름 성` 순서다. 형식이 틀리면 이름 없음으로 본다.
         */
        fun parseName(userJson: String?): String? {
            if (userJson.isNullOrBlank()) return null
            val nameNode = try {
                objectMapper.readTree(userJson).path("name")
            } catch (e: Exception) {
                return null
            }
            val familyFirst = listOf(nameNode.path("lastName"), nameNode.path("firstName"))
                .filter { it.isTextual }
                .map { it.asText().trim() }
                .filter { it.isNotEmpty() }
            if (familyFirst.isEmpty()) return null
            val isKorean = familyFirst.all { part -> part.all { it in '\uAC00'..'\uD7A3' } }
            return if (isKorean) familyFirst.joinToString("") else familyFirst.reversed().joinToString(" ")
        }
    }
}
