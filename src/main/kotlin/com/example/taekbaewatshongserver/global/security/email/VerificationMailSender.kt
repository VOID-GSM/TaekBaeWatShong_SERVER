package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import jakarta.mail.MessagingException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ClassPathResource
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Component
import org.springframework.web.util.HtmlUtils
import kotlin.text.Charsets.UTF_8

/**
 * 회원가입 인증번호 메일을 보낸다. 메일 계정(`MAIL_USERNAME`·`MAIL_PASSWORD`)이 비어 있어도 앱은 뜨고,
 * 발송 요청만 503으로 거절한다.
 *
 * 본문은 앱 디자인을 따른 HTML(`mail/verification-code.html`)과, HTML 을 못 보여 주는 메일 앱용 텍스트를 함께 담는다.
 * 마스코트 이미지는 외부 주소 대신 메일에 첨부(`cid:`)해 서버 밖 파일에 기대지 않는다.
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
        val minutes = EmailVerification.CODE_VALIDITY.toMinutes()
        try {
            val message = mailSender.createMimeMessage()
            MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, UTF_8.name()).apply {
                setFrom(senderAddress)
                setTo(recipient)
                setSubject(SUBJECT)
                setText(plainText(code, minutes), htmlText(code, minutes))
                addInline(MASCOT_CONTENT_ID, ClassPathResource(MASCOT_PATH), MASCOT_CONTENT_TYPE)
            }
            mailSender.send(message)
        } catch (e: MailException) {
            log.warn("Failed to send verification mail", e)
            throw EmailVerificationException.MailUnavailable()
        } catch (e: MessagingException) {
            log.warn("Failed to build verification mail", e)
            throw EmailVerificationException.MailUnavailable()
        }
    }

    private fun plainText(code: String, minutes: Long): String = """
        |택배왔숑 회원가입 인증번호입니다.
        |
        |인증번호: $code
        |
        |${minutes}분 안에 입력해 주세요.
        |본인이 요청하지 않았다면 이 메일을 무시해 주세요.
    """.trimMargin()

    private fun htmlText(code: String, minutes: Long): String = HTML_TEMPLATE
        .replace("{{code}}", HtmlUtils.htmlEscape(code))
        .replace("{{minutes}}", minutes.toString())

    companion object {
        const val SUBJECT = "[택배왔숑] 이메일 인증번호"
        const val MASCOT_CONTENT_ID = "mascot"
        private const val MASCOT_PATH = "mail/mascot.png"
        private const val MASCOT_CONTENT_TYPE = "image/png"

        /** 메일마다 읽지 않도록 한 번만 읽는다. 파일이 없으면 첫 발송이 아니라 클래스 로드 때 바로 드러난다. */
        private val HTML_TEMPLATE: String = ClassPathResource("mail/verification-code.html").getContentAsString(UTF_8)
    }
}
