package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.domain.auth.repository.EmailVerificationRepository
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmailVerificationServiceTest {

    private val repository: EmailVerificationRepository = mock(EmailVerificationRepository::class.java)
    private val userRepository: UserRepository = mock(UserRepository::class.java)
    private val mailSender: VerificationMailSender = mock(VerificationMailSender::class.java)
    private val service = EmailVerificationService(repository, userRepository, mailSender)

    private val email = "s25000@gsm.hs.kr"

    // Mockito 매처는 null을 돌려주므로, Kotlin의 non-null 인자 검사에 걸리지 않게 실제 값을 대신 돌려준다.
    private fun anyString(): String {
        ArgumentMatchers.anyString()
        return ""
    }

    private fun anyVerification(): EmailVerification {
        ArgumentMatchers.any(EmailVerification::class.java)
        return EmailVerification(email = email, codeHash = "", sentAt = LocalDateTime.now())
    }

    private fun captureVerification(captor: ArgumentCaptor<EmailVerification>): EmailVerification {
        captor.capture()
        return EmailVerification(email = email, codeHash = "", sentAt = LocalDateTime.now())
    }

    private fun stored(code: String, sentAt: LocalDateTime = LocalDateTime.now()) = EmailVerification(email = email, codeHash = service.hash(email, code), sentAt = sentAt)
        .also { `when`(repository.findByEmailForUpdate(email)).thenReturn(it) }

    @Test
    fun `인증번호는 항상 6자리 숫자다`() {
        repeat(200) { assertTrue(Regex("^\\d{6}$").matches(service.generateCode())) }
    }

    @Test
    fun `이미 가입된 이메일에는 메일을 보내지 않는다`() {
        `when`(userRepository.existsByEmail(email)).thenReturn(true)

        assertFailsWith<EmailVerificationException.AlreadyRegistered> { service.send(email) }

        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `처음 요청하면 해시만 저장하고 원문 인증번호를 메일로 보낸다`() {
        val captor = ArgumentCaptor.forClass(EmailVerification::class.java)
        `when`(repository.saveAndFlush(captureVerification(captor))).thenAnswer { it.arguments[0] }
        val codeCaptor = ArgumentCaptor.forClass(String::class.java)

        val response = service.send(email)

        verify(mailSender).sendCode(ArgumentMatchers.eq(email) ?: email, codeCaptor.capture() ?: "")
        val code = codeCaptor.value
        assertEquals(service.hash(email, code), captor.value.codeHash)
        assertNotEquals(code, captor.value.codeHash)
        assertEquals(300, response.expiresInSeconds)
        assertEquals(60, response.resendAvailableInSeconds)
    }

    @Test
    fun `1분 안에 다시 요청하면 429이고 메일을 보내지 않는다`() {
        stored("111111", sentAt = LocalDateTime.now().minusSeconds(10))

        assertFailsWith<EmailVerificationException.ResendTooSoon> { service.send(email) }

        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `1분이 지나 다시 요청하면 같은 행의 인증번호를 바꾼다`() {
        val verification = stored("111111", sentAt = LocalDateTime.now().minusMinutes(2))
        val oldHash = verification.codeHash

        service.send(email)

        assertNotEquals(oldHash, verification.codeHash)
        verify(repository, never()).saveAndFlush(anyVerification())
    }

    @Test
    fun `메일 발송이 실패하면 503을 그대로 던진다`() {
        `when`(repository.saveAndFlush(anyVerification())).thenAnswer { it.arguments[0] }
        doThrow(EmailVerificationException.MailUnavailable()).`when`(mailSender).sendCode(anyString(), anyString())

        assertFailsWith<EmailVerificationException.MailUnavailable> { service.send(email) }
    }

    @Test
    fun `맞는 인증번호면 인증 완료로 표시한다`() {
        val verification = stored("123456")

        service.confirm(email, "123456")

        assertNotNull(verification.verifiedAt)
    }

    @Test
    fun `틀린 인증번호는 실패 횟수를 늘리고 400이다`() {
        val verification = stored("123456")

        assertFailsWith<EmailVerificationException.CodeMismatch> { service.confirm(email, "654321") }

        assertEquals(1, verification.failedAttempts)
        assertNull(verification.verifiedAt)
    }

    @Test
    fun `5번 틀린 뒤에는 맞는 인증번호도 받지 않는다`() {
        val verification = stored("123456")
        repeat(EmailVerification.MAX_FAILED_ATTEMPTS) { verification.recordFailedAttempt() }

        assertFailsWith<EmailVerificationException.TooManyAttempts> { service.confirm(email, "123456") }
        assertNull(verification.verifiedAt)
    }

    @Test
    fun `만료된 인증번호는 맞아도 받지 않는다`() {
        stored("123456", sentAt = LocalDateTime.now().minusMinutes(6))

        assertFailsWith<EmailVerificationException.Expired> { service.confirm(email, "123456") }
    }

    @Test
    fun `인증번호를 받은 적 없으면 400이다`() {
        assertFailsWith<EmailVerificationException.NotRequested> { service.confirm(email, "123456") }
    }

    @Test
    fun `이미 확인한 인증번호를 다시 보내면 성공으로 본다`() {
        val verification = stored("123456", sentAt = LocalDateTime.now().minusMinutes(6))
        verification.markVerified(LocalDateTime.now().minusMinutes(2))

        service.confirm(email, "123456")
    }

    @Test
    fun `가입할 때 인증 기록이 없거나 확인 전이면 거절한다`() {
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email) }

        stored("123456")
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email) }
        verify(repository, never()).delete(anyVerification())
    }

    @Test
    fun `인증을 마친 이메일은 가입할 때 인증 기록을 지운다`() {
        val verification = stored("123456")
        verification.markVerified(LocalDateTime.now())

        service.consumeForSignUp(email)

        verify(repository).delete(verification)
    }

    @Test
    fun `틀린 횟수가 롤백되지 않도록 confirm은 CodeMismatch에서 커밋한다`() {
        val transactional = EmailVerificationService::class.java
            .getMethod("confirm", String::class.java, String::class.java)
            .getAnnotation(Transactional::class.java)

        assertNotNull(transactional)
        assertTrue(EmailVerificationException.CodeMismatch::class in transactional.noRollbackFor)
    }
}
