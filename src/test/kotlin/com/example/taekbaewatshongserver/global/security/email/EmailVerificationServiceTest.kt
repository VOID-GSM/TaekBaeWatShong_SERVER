package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.domain.auth.repository.EmailVerificationRepository
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.SimpleTransactionStatus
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
    private val rateLimiter: VerificationMailRateLimiter = mock(VerificationMailRateLimiter::class.java).also {
        `when`(it.tryAcquire(ArgumentMatchers.anyString() ?: "")).thenReturn(true)
    }

    // 발송 기록 트랜잭션에서 메일 발송 전에 커밋됐는지 확인하려고 commit 호출을 기록한다.
    private val events = mutableListOf<String>()
    private val transactionManager: PlatformTransactionManager = mock(PlatformTransactionManager::class.java).also {
        `when`(it.getTransaction(ArgumentMatchers.any())).thenReturn(SimpleTransactionStatus())
        doAnswer { events.add("commit") }.`when`(it).commit(ArgumentMatchers.any())
    }
    private val service = EmailVerificationService(repository, userRepository, mailSender, rateLimiter, transactionManager)

    private val email = "s25000@gsm.hs.kr"
    private val ip = "203.0.113.7"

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

    private fun stored(code: String, sentAt: LocalDateTime = LocalDateTime.now(), storedEmail: String = email) = EmailVerification(email = storedEmail, codeHash = service.hashVerificationCode(storedEmail, code), sentAt = sentAt)
        .also { `when`(repository.findByEmailForUpdate(email)).thenReturn(it) }

    @Test
    fun `인증번호는 항상 6자리 숫자다`() {
        repeat(200) { assertTrue(Regex("^\\d{6}$").matches(service.generateCode())) }
    }

    @Test
    fun `이미 가입된 이메일에는 메일을 보내지 않는다`() {
        `when`(userRepository.existsByEmail(email)).thenReturn(true)

        assertFailsWith<EmailVerificationException.AlreadyRegistered> { service.send(email, ip) }

        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `IP별·전체 발송 한도를 넘으면 가입 여부를 보기 전에 429다`() {
        `when`(rateLimiter.tryAcquire(ip)).thenReturn(false)

        assertFailsWith<EmailVerificationException.SendLimitExceeded> { service.send(email, ip) }

        verify(userRepository, never()).existsByEmail(anyString())
        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `처음 요청하면 해시만 저장하고 커밋한 뒤에 원문 인증번호를 메일로 보낸다`() {
        `when`(repository.saveAndFlush(anyVerification())).thenAnswer { it.arguments[0] }
        doAnswer { events.add("mail") }.`when`(mailSender).sendCode(anyString(), anyString())
        val captor = ArgumentCaptor.forClass(EmailVerification::class.java)
        val codeCaptor = ArgumentCaptor.forClass(String::class.java)

        val response = service.send(email, ip)

        verify(repository).saveAndFlush(captureVerification(captor))
        verify(mailSender).sendCode(ArgumentMatchers.eq(email) ?: email, codeCaptor.capture() ?: "")
        val code = codeCaptor.value
        assertEquals(service.hashVerificationCode(email, code), captor.value.codeHash)
        assertNotEquals(code, captor.value.codeHash)
        assertEquals(listOf("commit", "mail"), events)
        assertEquals(300, response.expiresInSeconds)
        assertEquals(60, response.resendAvailableInSeconds)
    }

    @Test
    fun `메일 발송은 트랜잭션 밖에서 한다`() {
        val transactional = EmailVerificationService::class.java
            .getMethod("send", String::class.java, String::class.java)
            .getAnnotation(Transactional::class.java)

        assertEquals(Propagation.NOT_SUPPORTED, transactional.propagation)
    }

    @Test
    fun `1분 안에 다시 요청하면 429이고 메일을 보내지 않는다`() {
        stored("111111", sentAt = LocalDateTime.now().minusSeconds(10))

        assertFailsWith<EmailVerificationException.ResendTooSoon> { service.send(email, ip) }

        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `하루 발송 횟수를 다 쓰면 429이고 메일을 보내지 않는다`() {
        val verification = stored("111111", sentAt = LocalDateTime.now().minusHours(1))
        verification.sendCount = EmailVerification.MAX_SENDS_PER_DAY

        assertFailsWith<EmailVerificationException.DailyLimitExceeded> { service.send(email, ip) }

        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `1분이 지나 다시 요청하면 같은 행의 인증번호를 바꾸고 끝난 인증은 남긴다`() {
        val verification = stored("111111", sentAt = LocalDateTime.now().minusMinutes(2))
        verification.markVerified(LocalDateTime.now().minusMinutes(1), "token-hash")
        val oldHash = verification.codeHash

        service.send(email, ip)

        assertNotEquals(oldHash, verification.codeHash)
        assertEquals("token-hash", verification.signUpTokenHash)
        verify(repository, never()).saveAndFlush(anyVerification())
    }

    @Test
    fun `처음 요청이 동시에 와서 교착 상태나 중복 저장이 나면 500이 아니라 429다`() {
        listOf(CannotAcquireLockException("deadlock"), DataIntegrityViolationException("duplicate")).forEach { failure ->
            doThrow(failure).`when`(repository).saveAndFlush(anyVerification())

            assertFailsWith<EmailVerificationException.ResendTooSoon> { service.send(email, ip) }
        }
        verify(mailSender, never()).sendCode(anyString(), anyString())
    }

    @Test
    fun `메일 발송이 실패하면 503을 그대로 던진다`() {
        `when`(repository.saveAndFlush(anyVerification())).thenAnswer { it.arguments[0] }
        doThrow(EmailVerificationException.MailUnavailable()).`when`(mailSender).sendCode(anyString(), anyString())

        assertFailsWith<EmailVerificationException.MailUnavailable> { service.send(email, ip) }
    }

    @Test
    fun `맞는 인증번호면 가입 토큰을 주고 그 해시만 저장한다`() {
        val verification = stored("123456")

        val response = service.confirm(email, "123456")

        assertNotNull(verification.verifiedAt)
        assertEquals(service.hashToken(response.signUpToken), verification.signUpTokenHash)
        assertEquals(1800, response.expiresInSeconds)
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
    fun `DB가 대소문자·악센트를 무시해 다른 주소의 행을 찾아도 쓰지 않는다`() {
        stored("123456", storedEmail = "s25000@gsm.hś.kr")

        assertFailsWith<EmailVerificationException.NotRequested> { service.confirm(email, "123456") }
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email, "token") }
    }

    @Test
    fun `가입할 때 인증 기록이 없거나 확인 전이면 거절한다`() {
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email, "token") }

        stored("123456")
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email, "token") }
        verify(repository, never()).delete(anyVerification())
    }

    @Test
    fun `인증을 마쳤어도 가입 토큰이 없거나 다르면 거절한다`() {
        val verification = stored("123456")
        service.confirm(email, "123456")

        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email, null) }
        assertFailsWith<EmailVerificationException.NotVerified> { service.consumeForSignUp(email, "someone-else") }
        verify(repository, never()).delete(verification)
    }

    @Test
    fun `인증할 때 받은 토큰을 내면 가입할 때 인증 기록을 지운다`() {
        val verification = stored("123456")
        val token = service.confirm(email, "123456").signUpToken

        service.consumeForSignUp(email, token)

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
