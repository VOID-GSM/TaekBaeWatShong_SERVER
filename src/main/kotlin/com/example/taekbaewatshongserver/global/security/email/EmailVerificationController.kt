package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.dto.request.EmailVerificationConfirmRequest
import com.example.taekbaewatshongserver.domain.auth.dto.request.EmailVerificationSendRequest
import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationConfirmResponse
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
import jakarta.servlet.http.HttpServletRequest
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

            - 인증번호는 **5분** 동안 유효하다. 다시 보내면 이전 인증번호는 쓸 수 없다.
            - 같은 이메일로는 **1분**에 한 번, **하루 5번**까지 보낼 수 있다.
            - 요청한 IP마다 한 시간에 보낼 수 있는 수와, 서비스 전체가 하루에 보낼 수 있는 수에도 상한이 있다(가입된 이메일 요청도 센다).
            - 이미 가입된 이메일(소셜 로그인 가입 포함)에는 보내지 않는다.
            - 이미 인증을 마친 이메일로 다시 보내도 그 인증(가입 토큰)은 유지된다.
            - 메일은 발송 기록을 저장한 뒤 보낸다. 발송이 실패(503)해도 1분 대기와 하루 횟수에 들어간다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "발송 성공"),
        ApiResponse(responseCode = "400", description = "이메일 형식 오류 / 255자 초과", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
        ApiResponse(responseCode = "409", description = "이미 가입된 이메일", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
        ApiResponse(
            responseCode = "429",
            description = "1분 안에 다시 요청함 / 이 이메일의 하루 발송 횟수 초과 / IP별·전체 발송 한도 초과",
            content = [Content(schema = Schema(implementation = ErrorResponse::class))],
        ),
        ApiResponse(responseCode = "503", description = "메일 발송 실패 또는 메일 설정 없음", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
    )
    @PostMapping
    fun send(
        @Valid @RequestBody request: EmailVerificationSendRequest,
        httpRequest: HttpServletRequest,
    ): ResponseEntity<EmailVerificationSendResponse> = ResponseEntity.ok(emailVerificationService.send(request.email, httpRequest.remoteAddr))

    @Operation(
        summary = "회원가입 인증번호 확인",
        description = """
            메일로 받은 인증번호를 확인하고 가입 토큰(`signUpToken`)을 준다. **30분 안에** 이 토큰을 `verificationToken`으로 보내 같은 이메일로 회원가입해야 한다.

            - 이메일은 인증번호를 받을 때와 글자까지 같아야 한다(대소문자 포함).
            - 5번 틀리면 그 인증번호는 더 쓸 수 없으니 인증번호를 다시 받아야 한다.
            - 같은 인증번호로 다시 확인하면 새 가입 토큰을 주고, 이전 토큰은 쓸 수 없다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "인증 성공. 가입 토큰을 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "형식 오류 / 인증번호를 받은 적 없음 / 만료 / 불일치",
            content = [Content(schema = Schema(implementation = ErrorResponse::class))],
        ),
        ApiResponse(responseCode = "429", description = "5번 이상 틀림", content = [Content(schema = Schema(implementation = ErrorResponse::class))]),
    )
    @PostMapping("/confirm")
    fun confirm(@Valid @RequestBody request: EmailVerificationConfirmRequest): ResponseEntity<EmailVerificationConfirmResponse> = ResponseEntity.ok(emailVerificationService.confirm(request.email, request.code))
}
