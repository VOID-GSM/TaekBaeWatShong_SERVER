package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.mail.MailSendException
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VerificationMailSenderTest {

    private val javaMailSender: JavaMailSender = mock(JavaMailSender::class.java)

    @Suppress("UNCHECKED_CAST")
    private fun provider(sender: JavaMailSender?): ObjectProvider<JavaMailSender> = (mock(ObjectProvider::class.java) as ObjectProvider<JavaMailSender>).also { `when`(it.ifAvailable).thenReturn(sender) }

    private fun anyMessage(): SimpleMailMessage {
        ArgumentMatchers.any(SimpleMailMessage::class.java)
        return SimpleMailMessage()
    }

    @Test
    fun `보낸 사람 주소가 없으면 보내지 않고 503이다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "")

        assertFailsWith<EmailVerificationException.MailUnavailable> { sender.sendCode("s25000@gsm.hs.kr", "042517") }
    }

    @Test
    fun `SMTP 오류는 503으로 바꾼다`() {
        doThrow(MailSendException("down")).`when`(javaMailSender).send(anyMessage())
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")

        assertFailsWith<EmailVerificationException.MailUnavailable> { sender.sendCode("s25000@gsm.hs.kr", "042517") }
    }

    @Test
    fun `받는 사람과 인증번호를 담아 보낸다`() {
        val sender = VerificationMailSender(provider(javaMailSender), senderAddress = "noreply@example.com")
        val captor = ArgumentCaptor.forClass(SimpleMailMessage::class.java)

        sender.sendCode("s25000@gsm.hs.kr", "042517")

        verify(javaMailSender).send(captor.capture() ?: SimpleMailMessage())
        assertEquals("noreply@example.com", captor.value.from)
        assertEquals(listOf("s25000@gsm.hs.kr"), captor.value.to?.toList())
        assertTrue(captor.value.text!!.contains("042517"))
    }
}
