package com.example.taekbaewatshongserver.global.security

import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint

/**
 * 인증되지 않은 요청(토큰 없음·만료·위조, 탈퇴한 계정의 남은 토큰)에 로그인 페이지 리다이렉트(302) 대신 401과 `ErrorResponse` 본문을 준다.
 * 앱과 키오스크는 이 401을 보고 `POST /auth/refresh`로 재발급한다. 소셜 로그인 시작·콜백은 이 진입점을 거치지 않고 그대로 리다이렉트된다.
 */
class JsonAuthenticationEntryPoint(
    private val objectMapper: ObjectMapper,
) : AuthenticationEntryPoint {

    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException,
    ) {
        response.status = HttpStatus.UNAUTHORIZED.value()
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        objectMapper.writeValue(response.outputStream, ErrorResponse(MESSAGE))
    }

    companion object {
        const val MESSAGE = "로그인이 필요합니다."
    }
}
