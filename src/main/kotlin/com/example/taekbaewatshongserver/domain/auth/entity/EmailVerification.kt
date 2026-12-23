package com.example.taekbaewatshongserver.domain.auth.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.LocalDateTime

/**
 * 이메일 회원가입 전 인증번호 확인 기록. 이메일마다 한 행만 두고, 재발송하면 같은 행의 인증번호를 바꾼다.
 * 가입에 성공하면 지운다.
 */
@Entity
@Table(name = "email_verifications")
class EmailVerification(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false, unique = true, updatable = false)
    val email: String,

    // 인증번호 원문은 저장하지 않는다.
    @Column(nullable = false, length = 64)
    var codeHash: String,

    @Column(nullable = false)
    var sentAt: LocalDateTime,

    @Column(nullable = false)
    var failedAttempts: Int = 0,

    @Column
    var verifiedAt: LocalDateTime? = null,
) {

    fun canResend(now: LocalDateTime): Boolean = !now.isBefore(sentAt.plus(RESEND_COOLDOWN))

    fun isCodeExpired(now: LocalDateTime): Boolean = !now.isBefore(sentAt.plus(CODE_VALIDITY))

    val hasExhaustedAttempts: Boolean
        get() = failedAttempts >= MAX_FAILED_ATTEMPTS

    fun isVerifiedForSignUp(now: LocalDateTime): Boolean = verifiedAt?.let { now.isBefore(it.plus(SIGNUP_WINDOW)) } ?: false

    /** 새 인증번호로 바꾼다. 이전 인증 결과와 실패 횟수도 함께 초기화한다. */
    fun reissue(codeHash: String, now: LocalDateTime) {
        this.codeHash = codeHash
        this.sentAt = now
        this.failedAttempts = 0
        this.verifiedAt = null
    }

    fun recordFailedAttempt() {
        failedAttempts += 1
    }

    fun markVerified(now: LocalDateTime) {
        verifiedAt = now
    }

    companion object {
        val CODE_VALIDITY: Duration = Duration.ofMinutes(5)
        val RESEND_COOLDOWN: Duration = Duration.ofSeconds(60)
        val SIGNUP_WINDOW: Duration = Duration.ofMinutes(30)
        const val MAX_FAILED_ATTEMPTS = 5
    }
}
