package com.example.taekbaewatshongserver.domain.auth.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

@Schema(description = "회원가입 인증번호 발송 요청")
data class EmailVerificationSendRequest(
    @field:Schema(description = "인증번호를 받을 이메일 (최대 255자)", example = "s25000@gsm.hs.kr", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    @field:Pattern(regexp = EmailVerificationRequestRules.EMAIL_PATTERN, message = "올바른 이메일 형식이 아닙니다.")
    @field:Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.")
    val email: String,
)
