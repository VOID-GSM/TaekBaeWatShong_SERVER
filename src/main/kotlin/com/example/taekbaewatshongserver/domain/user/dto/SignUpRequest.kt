package com.example.taekbaewatshongserver.domain.user.dto

import com.example.taekbaewatshongserver.domain.user.entity.Role
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "회원가입 요청")
data class SignUpRequest(
    @field:Schema(description = "이메일 (최대 255자)", example = "s25000@gsm.hs.kr", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    val email: String,
    @field:Schema(description = "비밀번호 (8자 이상, UTF-8 기준 72바이트 이하)", example = "password1234", requiredMode = Schema.RequiredMode.REQUIRED)
    val password: String,
    @field:Schema(description = "이름 (공백 불가, 최대 255자)", example = "홍길동", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    val name: String,
    @field:Schema(description = "역할. STUDENT(학생) 또는 TEACHER(선생님)만 가능", example = "STUDENT", requiredMode = Schema.RequiredMode.REQUIRED)
    val role: Role,
    @field:Schema(description = "학번 4자리 숫자. STUDENT면 필수, TEACHER면 무시된다.", example = "2101")
    val studentNumber: String? = null,
    @field:Schema(
        description = "이메일 인증 확인(`POST /auth/email/verification/confirm`) 응답의 `signUpToken`. 없거나 틀리면 400.",
        example = "q3J9vX0bA1c2D3e4F5g6H7i8J9k0L1m2N3o4P5q6R7s",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val verificationToken: String? = null,
)
