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
 *
 * 대기 중인 인증번호와 인증 완료 상태(가입 토큰)는 따로 둔다. 누구나 재발송할 수 있으므로,
 * 재발송이 이미 끝난 인증을 지우면 다른 사람이 남의 가입을 계속 막을 수 있다.
 */
@Entity
@Table(name = "email_verifications")
class EmailVerification(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    // MySQL 기본 비교 방식(utf8mb4_0900_ai_ci)은 대소문자·악센트를 무시해 다른 주소를 같은 행으로 찾는다. 이 테이블은 정확히 같은 주소만 같은 행으로 본다.
    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "varchar(255) character set utf8mb4 collate utf8mb4_bin")
    val email: String,

    // 인증번호 원문은 저장하지 않는다.
    @Column(nullable = false, length = 64)
    var codeHash: String,

    @Column(nullable = false)
    var sentAt: LocalDateTime,

    @Column(nullable = false)
    var failedAttempts: Int = 0,

    /** 하루 발송 횟수를 세기 시작한 시각. 재발송마다 실패 횟수가 초기화되므로, 하루에 시도할 수 있는 총횟수는 이 발송 횟수로 묶는다. */
    @Column(nullable = false)
    var sendWindowStartedAt: LocalDateTime = sentAt,

    @Column(nullable = false)
    var sendCount: Int = 1,

    @Column
    var verifiedAt: LocalDateTime? = null,

    // 인증번호를 맞힌 사람에게만 준 가입 토큰의 해시. 가입할 때 이 토큰을 내야 하므로, 인증이 끝난 이메일이라도 다른 사람이 가입할 수 없다.
    @Column(length = 64)
    var signUpTokenHash: String? = null,
) {

    fun canResend(now: LocalDateTime): Boolean = !now.isBefore(sentAt.plus(RESEND_COOLDOWN))

    fun hasReachedDailySendLimit(now: LocalDateTime): Boolean = !isSendWindowOver(now) && sendCount >= MAX_SENDS_PER_DAY

    fun isCodeExpired(now: LocalDateTime): Boolean = !now.isBefore(sentAt.plus(CODE_VALIDITY))

    val hasExhaustedAttempts: Boolean
        get() = failedAttempts >= MAX_FAILED_ATTEMPTS

    fun isVerifiedForSignUp(now: LocalDateTime): Boolean = verifiedAt?.let { now.isBefore(it.plus(SIGNUP_WINDOW)) } ?: false

    /** 새 인증번호로 바꾼다. 이번 인증번호의 실패 횟수는 초기화하고, 이미 끝난 인증(가입 토큰)은 그대로 둔다. */
    fun reissue(codeHash: String, now: LocalDateTime) {
        if (isSendWindowOver(now)) {
            sendWindowStartedAt = now
            sendCount = 0
        }
        this.codeHash = codeHash
        this.sentAt = now
        this.failedAttempts = 0
        this.sendCount += 1
    }

    fun recordFailedAttempt() {
        failedAttempts += 1
    }

    fun markVerified(now: LocalDateTime, signUpTokenHash: String) {
        verifiedAt = now
        this.signUpTokenHash = signUpTokenHash
    }

    private fun isSendWindowOver(now: LocalDateTime): Boolean = !now.isBefore(sendWindowStartedAt.plus(SEND_WINDOW))

    companion object {
        val CODE_VALIDITY: Duration = Duration.ofMinutes(5)
        val RESEND_COOLDOWN: Duration = Duration.ofSeconds(60)
        val SIGNUP_WINDOW: Duration = Duration.ofMinutes(30)
        val SEND_WINDOW: Duration = Duration.ofHours(24)
        const val MAX_FAILED_ATTEMPTS = 5

        /** 이메일 하나에 하루 보낼 수 있는 인증번호 수. 하루 총 시도 횟수는 이 값 × [MAX_FAILED_ATTEMPTS]를 넘지 않는다. */
        const val MAX_SENDS_PER_DAY = 5
    }
}
