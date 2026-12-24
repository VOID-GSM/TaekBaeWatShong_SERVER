package com.example.taekbaewatshongserver.domain.auth.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "인증번호 확인 결과")
data class EmailVerificationConfirmResponse(
    @field:Schema(
        description = "회원가입(`POST /auth/email/signup`)에 `verificationToken`으로 그대로 보낼 일회용 토큰. 인증번호를 맞힌 사람만 받으므로, 인증이 끝난 이메일이라도 이 토큰 없이는 가입할 수 없다.",
        example = "q3J9vX0bA1c2D3e4F5g6H7i8J9k0L1m2N3o4P5q6R7s",
    )
    val signUpToken: String,
    @field:Schema(description = "가입 토큰 유효 시간(초)", example = "1800")
    val expiresInSeconds: Long,
)
