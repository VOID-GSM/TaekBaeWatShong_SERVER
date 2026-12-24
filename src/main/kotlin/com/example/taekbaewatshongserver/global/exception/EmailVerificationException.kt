package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class EmailVerificationException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class AlreadyRegistered(
        message: String = "이미 가입된 이메일입니다.",
    ) : EmailVerificationException(HttpStatus.CONFLICT, message)

    class ResendTooSoon(
        message: String = "인증번호는 1분에 한 번만 받을 수 있습니다. 잠시 후 다시 시도해 주세요.",
    ) : EmailVerificationException(HttpStatus.TOO_MANY_REQUESTS, message)

    class DailyLimitExceeded(
        message: String = "이 이메일로는 오늘 인증번호를 더 받을 수 없습니다. 내일 다시 시도해 주세요.",
    ) : EmailVerificationException(HttpStatus.TOO_MANY_REQUESTS, message)

    class SendLimitExceeded(
        message: String = "인증번호 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.",
    ) : EmailVerificationException(HttpStatus.TOO_MANY_REQUESTS, message)

    class NotRequested(
        message: String = "인증번호를 먼저 받아 주세요.",
    ) : EmailVerificationException(HttpStatus.BAD_REQUEST, message)

    class Expired(
        message: String = "인증번호가 만료되었습니다. 인증번호를 다시 받아 주세요.",
    ) : EmailVerificationException(HttpStatus.BAD_REQUEST, message)

    class CodeMismatch(
        message: String = "인증번호가 올바르지 않습니다.",
    ) : EmailVerificationException(HttpStatus.BAD_REQUEST, message)

    class TooManyAttempts(
        message: String = "인증번호를 여러 번 틀렸습니다. 인증번호를 다시 받아 주세요.",
    ) : EmailVerificationException(HttpStatus.TOO_MANY_REQUESTS, message)

    class NotVerified(
        message: String = "이메일 인증을 먼저 완료해 주세요. 인증 후 30분이 지났다면 인증번호를 다시 받아 주세요.",
    ) : EmailVerificationException(HttpStatus.BAD_REQUEST, message)

    class MailUnavailable(
        message: String = "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.",
    ) : EmailVerificationException(HttpStatus.SERVICE_UNAVAILABLE, message)
}
