package com.example.taekbaewatshongserver.domain.auth.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

@Schema(description = "회원가입 인증번호 확인 요청")
data class EmailVerificationConfirmRequest(
    @field:Schema(description = "인증번호를 받은 이메일", example = "s25000@gsm.hs.kr", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    @field:Pattern(regexp = EmailVerificationRequestRules.EMAIL_PATTERN, message = "올바른 이메일 형식이 아닙니다.")
    @field:Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.")
    val email: String,
    @field:Schema(description = "메일로 받은 6자리 인증번호", example = "042517", requiredMode = Schema.RequiredMode.REQUIRED)
    @field:Pattern(regexp = "^\\d{6}$", message = "인증번호는 6자리 숫자입니다.")
    val code: String,
)

object EmailVerificationRequestRules {
    // EmailAuthController의 가입 이메일 검사와 같은 식이다.
    const val EMAIL_PATTERN = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"
}
