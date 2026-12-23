package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.dto.request.EmailVerificationConfirmRequest
import com.example.taekbaewatshongserver.domain.auth.dto.request.EmailVerificationSendRequest
import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationSendResponse
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.EMAIL_AUTH)
@SecurityRequirements
@RestController
@RequestMapping("/auth/email/verification")
class EmailVerificationController(
    private val emailVerificationService: EmailVerificationService,
) {

    @Operation(
        summary = "회원가입 인증번호 발송",
        description = """
            이메일로 6자리 인증번호를 보낸다. 학생·선생님 이메일 회원가입(`POST /auth/email/signup`) 전에 거쳐야 한다.

            - 인증번호는 **5분** 동안 유효하다.
            - 같은 이메일로는 **1분**에 한 번만 보낼 수 있다. 다시 보내면 이전 인증번호는 쓸 수 없다.
            - 이미 가입된 이메일(소셜 로그인 가입 포함)에는 보내지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "발송 성공"),
        ApiResponse(responseCode = "400", description = "이메일 형식 오류 / 255자 초과", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
        ApiResponse(responseCode = "409", description = "이미 가입된 이메일", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
        ApiResponse(responseCode = "429", description = "1분 안에 다시 요청함", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
        ApiResponse(responseCode = "503", description = "메일 발송 실패 또는 메일 설정 없음", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
    )
    @PostMapping
    fun send(@Valid @RequestBody request: EmailVerificationSendRequest): ResponseEntity<EmailVerificationSendResponse> = ResponseEntity.ok(emailVerificationService.send(request.email))

    @Operation(
        summary = "회원가입 인증번호 확인",
        description = """
            메일로 받은 인증번호를 확인한다. 성공하면 **30분 안에** 같은 이메일로 회원가입해야 한다.

            - 5번 틀리면 그 인증번호는 더 쓸 수 없으니 인증번호를 다시 받아야 한다.
            - 이미 확인된 인증번호를 다시 보내도 성공(204)으로 응답한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "인증 성공"),
        ApiResponse(
            responseCode = "400",
            description = "형식 오류 / 인증번호를 받은 적 없음 / 만료 / 불일치",
            content = [Content(schema = Schema(implementation = ErrorResponse::class))],
        ),
        ApiResponse(responseCode = "429", description = "5번 이상 틀림", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
    )
    @PostMapping("/confirm")
    fun confirm(@Valid @RequestBody request: EmailVerificationConfirmRequest): ResponseEntity<Void> {
        emailVerificationService.confirm(request.email, request.code)
        return ResponseEntity.noContent().build()
    }
}
