package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.mail.MailException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.stereotype.Component

/**
 * 회원가입 인증번호 메일을 보낸다. 메일 계정(`MAIL_USERNAME`·`MAIL_PASSWORD`)이 비어 있어도 앱은 뜨고,
 * 발송 요청만 503으로 거절한다.
 */
@Component
class VerificationMailSender(
    private val mailSenderProvider: ObjectProvider<JavaMailSender>,
    @Value("\${app.mail.from:}") private val senderAddress: String,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun sendCode(recipient: String, code: String) {
        val mailSender = mailSenderProvider.ifAvailable
        if (mailSender == null || senderAddress.isBlank()) {
            log.warn("Verification mail is not configured: set MAIL_USERNAME and MAIL_PASSWORD")
            throw EmailVerificationException.MailUnavailable()
        }
        // apply 블록 안에서는 from이 SimpleMailMessage의 속성으로 해석되므로 바깥 값은 이름을 달리 둔다.
        val message = SimpleMailMessage().apply {
            setFrom(senderAddress)
            setTo(recipient)
            subject = "[택배왔숑] 이메일 인증번호"
            text = """
                |택배왔숑 회원가입 인증번호입니다.
                |
                |인증번호: $code
                |
                |${EmailVerification.CODE_VALIDITY.toMinutes()}분 안에 입력해 주세요.
                |본인이 요청하지 않았다면 이 메일을 무시해 주세요.
            """.trimMargin()
        }
        try {
            mailSender.send(message)
        } catch (e: MailException) {
            log.warn("Failed to send verification mail", e)
            throw EmailVerificationException.MailUnavailable()
        }
    }
}
