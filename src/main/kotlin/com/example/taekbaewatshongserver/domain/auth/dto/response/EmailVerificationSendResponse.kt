package com.example.taekbaewatshongserver.domain.auth.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "인증번호 발송 결과")
data class EmailVerificationSendResponse(
    @field:Schema(description = "인증번호 유효 시간(초)", example = "300")
    val expiresInSeconds: Long,
    @field:Schema(description = "같은 이메일로 다시 받을 수 있을 때까지 남은 시간(초)", example = "60")
    val resendAvailableInSeconds: Long,
)
