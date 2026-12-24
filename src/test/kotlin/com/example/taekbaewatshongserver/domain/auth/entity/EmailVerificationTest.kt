package com.example.taekbaewatshongserver.domain.auth.entity

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmailVerificationTest {

    private val sentAt = LocalDateTime.of(2026, 12, 23, 10, 0, 0)

    private fun verification() = EmailVerification(email = "s25000@gsm.hs.kr", codeHash = "hash", sentAt = sentAt)

    @Test
    fun `재발송은 보낸 지 정확히 60초부터 가능하다`() {
        val verification = verification()

        assertFalse(verification.canResend(sentAt.plusSeconds(59)))
        assertTrue(verification.canResend(sentAt.plusSeconds(60)))
    }

    @Test
    fun `인증번호는 보낸 지 정확히 5분이 되면 만료된다`() {
        val verification = verification()

        assertFalse(verification.isCodeExpired(sentAt.plusMinutes(5).minusSeconds(1)))
        assertTrue(verification.isCodeExpired(sentAt.plusMinutes(5)))
    }

    @Test
    fun `5번 틀리면 더 시도할 수 없다`() {
        val verification = verification()

        repeat(4) { verification.recordFailedAttempt() }
        assertFalse(verification.hasExhaustedAttempts)
        verification.recordFailedAttempt()
        assertTrue(verification.hasExhaustedAttempts)
    }

    @Test
    fun `가입은 인증한 뒤 30분 안에만 할 수 있다`() {
        val verification = verification()
        assertFalse(verification.isVerifiedForSignUp(sentAt))

        val verifiedAt = sentAt.plusMinutes(1)
        verification.markVerified(verifiedAt, "token-hash")

        assertTrue(verification.isVerifiedForSignUp(verifiedAt.plusMinutes(30).minusSeconds(1)))
        assertFalse(verification.isVerifiedForSignUp(verifiedAt.plusMinutes(30)))
    }

    @Test
    fun `재발송하면 이번 인증번호의 실패 횟수만 초기화하고 끝난 인증은 남긴다`() {
        val verification = verification()
        repeat(5) { verification.recordFailedAttempt() }
        val verifiedAt = sentAt.plusMinutes(1)
        verification.markVerified(verifiedAt, "token-hash")

        val resentAt = sentAt.plusMinutes(2)
        verification.reissue("new-hash", resentAt)

        assertEquals("new-hash", verification.codeHash)
        assertEquals(resentAt, verification.sentAt)
        assertEquals(0, verification.failedAttempts)
        assertEquals(verifiedAt, verification.verifiedAt)
        assertEquals("token-hash", verification.signUpTokenHash)
    }

    @Test
    fun `하루에 5번까지만 보낼 수 있고 24시간이 지나면 다시 센다`() {
        val verification = verification()
        (1..4).forEach { verification.reissue("hash-$it", sentAt.plusMinutes(it.toLong())) }
        assertEquals(EmailVerification.MAX_SENDS_PER_DAY, verification.sendCount)
        assertTrue(verification.hasReachedDailySendLimit(sentAt.plusHours(23)))

        assertFalse(verification.hasReachedDailySendLimit(sentAt.plusHours(24)))
        verification.reissue("next-day", sentAt.plusHours(24))
        assertEquals(1, verification.sendCount)
        assertEquals(sentAt.plusHours(24), verification.sendWindowStartedAt)
    }
}
