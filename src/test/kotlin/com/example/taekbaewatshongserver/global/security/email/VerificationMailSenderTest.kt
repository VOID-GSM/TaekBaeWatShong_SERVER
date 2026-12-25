package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.mail.MailSendException
import org.springframework.mail.javamail.JavaMailSender
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VerificationMailSenderTest {

    private val javaMailSender: JavaMailSender = mock(JavaMailSender::class.java).also {
        `when`(it.createMimeMessage()).thenAnswer { MimeMessage(Session.getInstance(Properties())) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun provider(sender: JavaMailSender?): ObjectProvider<JavaMailSender> = (mock(ObjectProvider::class.java) as ObjectProvider<JavaMailSender>).also { `when`(it.ifAvailable).thenReturn(sender) }

    private fun anyMimeMessage(): MimeMessage {
        ArgumentMatchers.any(MimeMessage::class.java)
        return MimeMessage(null as Session?)
    }

    private fun sentMessage(): MimeMessage {
        val captor = ArgumentCaptor.forClass(MimeMessage::class.java)
        verify(javaMailSender).send(captor.capture() ?: MimeMessage(null as Session?))
        // 실제 발송처럼 헤더(Content-Type 등)를 확정한다. 확정 전에는 모든 파트가 text/plain 으로 보인다.
        return captor.value.also { it.saveChanges() }
    }

    /** 멀티파트를 펼쳐 잎 파트만 모은다 (텍스트·HTML·첨부 이미지). */
    private fun leafParts(part: Part): List<Part> = when (val content = part.content) {
        is Multipart -> (0 until content.count).flatMap { leafParts(content.getBodyPart(it)) }
        else -> listOf(part)
    }

    private fun textOf(message: MimeMessage, mimeType: String): String = leafParts(message).first { it.isMimeType(mimeType) }.content as String

    @Test
    fun `보낸 사람 주소가 없으면 보내지 않고 503이다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "")

        assertFailsWith<EmailVerificationException.MailUnavailable> { sender.sendCode("s25000@gsm.hs.kr", "042517") }
        verify(javaMailSender, never()).send(anyMimeMessage())
    }

    @Test
    fun `SMTP 오류는 503으로 바꾼다`() {
        doThrow(MailSendException("down")).`when`(javaMailSender).send(anyMimeMessage())
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")

        assertFailsWith<EmailVerificationException.MailUnavailable> { sender.sendCode("s25000@gsm.hs.kr", "042517") }
    }

    @Test
    fun `받는 사람과 제목을 담아 보낸다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")

        sender.sendCode("s25000@gsm.hs.kr", "042517")

        val message = sentMessage()
        assertEquals("noreply@example.com", message.from.single().toString())
        assertEquals("s25000@gsm.hs.kr", message.allRecipients.single().toString())
        assertEquals(VerificationMailSender.SUBJECT, message.subject)
    }

    @Test
    fun `HTML 본문과 텍스트 본문에 인증번호와 유효 시간을 모두 담는다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")

        sender.sendCode("s25000@gsm.hs.kr", "042517")

        val message = sentMessage()
        val html = textOf(message, "text/html")
        val plain = textOf(message, "text/plain")
        assertTrue(html.contains("042517"))
        assertTrue(html.contains("5분 안에 입력해 주세요"))
        assertFalse(html.contains("{{"), "채우지 않은 자리표시자가 남아 있다")
        assertTrue(plain.contains("인증번호: 042517"))
        assertTrue(plain.contains("5분 안에 입력해 주세요."))
    }

    @Test
    fun `HTML 이 참조하는 마스코트 이미지를 메일에 첨부한다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")

        sender.sendCode("s25000@gsm.hs.kr", "042517")

        val message = sentMessage()
        assertTrue(textOf(message, "text/html").contains("cid:${VerificationMailSender.MASCOT_CONTENT_ID}"))
        val image = leafParts(message).filterIsInstance<MimeBodyPart>().firstOrNull { it.isMimeType("image/png") }
        assertNotNull(image)
        assertEquals("<${VerificationMailSender.MASCOT_CONTENT_ID}>", image.contentID)
        assertEquals(Part.INLINE, image.disposition)
    }
}
