package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationConfirmResponse
import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationSendResponse
import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.domain.auth.repository.EmailVerificationRepository
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64
import java.util.HexFormat

@Service
@Transactional(readOnly = true)
class EmailVerificationService(
    private val emailVerificationRepository: EmailVerificationRepository,
    private val userRepository: UserRepository,
    private val verificationMailSender: VerificationMailSender,
    private val rateLimiter: VerificationMailRateLimiter,
    transactionManager: PlatformTransactionManager,
) {

    private val secureRandom = SecureRandom()

    // 발송 기록만 짧은 트랜잭션으로 커밋하고, 메일은 그 뒤 트랜잭션 밖에서 보낸다.
    private val writeTransaction = TransactionTemplate(transactionManager)

    /**
     * 인증번호를 메일로 보낸다.
     *
     * SMTP 응답을 기다리는 동안 DB 커넥션과 행 잠금을 쥐지 않도록 메일은 커밋한 뒤에 보낸다.
     * 그래서 발송이 실패해도 이번 발송은 재발송 대기(1분)와 하루 발송 횟수에 들어간다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun send(email: String, clientIp: String): EmailVerificationSendResponse {
        // 가입 여부를 확인하기 전에 센다. 가입된 주소(409)도 한 번으로 세야 주소 목록을 훑는 데 제한이 걸린다.
        if (!rateLimiter.tryAcquire(clientIp)) {
            throw EmailVerificationException.SendLimitExceeded()
        }
        val code = generateCode()
        try {
            writeTransaction.executeWithoutResult { recordSend(email, code, LocalDateTime.now()) }
        } catch (e: DataIntegrityViolationException) {
            // 같은 이메일로 동시에 처음 요청한 경우. 먼저 저장된 요청이 메일을 보낸다.
            throw EmailVerificationException.ResendTooSoon()
        } catch (e: PessimisticLockingFailureException) {
            // 없는 행을 잠글 때 걸리는 gap lock 끼리 부딪혀 한쪽이 교착 상태로 실패한 경우. 원인은 위와 같다.
            throw EmailVerificationException.ResendTooSoon()
        }

        verificationMailSender.sendCode(email, code)
        return EmailVerificationSendResponse(
            expiresInSeconds = EmailVerification.CODE_VALIDITY.seconds,
            resendAvailableInSeconds = EmailVerification.RESEND_COOLDOWN.seconds,
        )
    }

    private fun recordSend(email: String, code: String, now: LocalDateTime) {
        if (userRepository.existsByEmail(email)) {
            throw EmailVerificationException.AlreadyRegistered()
        }
        val existing = emailVerificationRepository.findByEmailForUpdate(email)
        if (existing == null) {
            emailVerificationRepository.saveAndFlush(EmailVerification(email = email, codeHash = hashVerificationCode(email, code), sentAt = now))
            return
        }
        if (!existing.canResend(now)) throw EmailVerificationException.ResendTooSoon()
        if (existing.hasReachedDailySendLimit(now)) throw EmailVerificationException.DailyLimitExceeded()
        existing.reissue(hashVerificationCode(email, code), now)
    }

    /**
     * 인증번호를 확인하고, 맞으면 가입 토큰을 준다. 가입할 때 이 토큰을 함께 내야 한다.
     * 틀린 횟수는 예외로 끝나도 남아야 한다. noRollbackFor가 없으면 실패 기록이 롤백되어 무제한으로 시도할 수 있다.
     */
    @Transactional(noRollbackFor = [EmailVerificationException.CodeMismatch::class])
    fun confirm(email: String, code: String): EmailVerificationConfirmResponse {
        val now = LocalDateTime.now()
        val verification = findExactlyForUpdate(email) ?: throw EmailVerificationException.NotRequested()

        if (verification.hasExhaustedAttempts) throw EmailVerificationException.TooManyAttempts()
        if (verification.isCodeExpired(now)) throw EmailVerificationException.Expired()
        if (!constantTimeEquals(verification.codeHash, hashVerificationCode(email, code))) {
            verification.recordFailedAttempt()
            throw EmailVerificationException.CodeMismatch()
        }

        val signUpToken = generateSignUpToken()
        verification.markVerified(now, hashToken(signUpToken))
        return EmailVerificationConfirmResponse(
            signUpToken = signUpToken,
            expiresInSeconds = EmailVerification.SIGNUP_WINDOW.seconds,
        )
    }

    /**
     * 회원가입 트랜잭션 안에서 부른다. 인증을 마친 지 30분이 지나지 않았고 그때 받은 가입 토큰을 낸 경우만 통과시키고, 인증 기록을 지운다.
     */
    @Transactional
    fun consumeForSignUp(email: String, signUpToken: String?) {
        val verification = findExactlyForUpdate(email)
        val tokenHash = verification?.signUpTokenHash
        val valid = verification != null &&
            verification.isVerifiedForSignUp(LocalDateTime.now()) &&
            tokenHash != null &&
            signUpToken != null &&
            constantTimeEquals(tokenHash, hashToken(signUpToken))
        if (!valid) {
            throw EmailVerificationException.NotVerified()
        }
        emailVerificationRepository.delete(verification!!)
    }

    // 이전에 대소문자·악센트를 무시하는 비교 방식으로 테이블이 만들어진 환경에서도, 다른 주소의 행을 쓰지 않게 한 번 더 확인한다.
    private fun findExactlyForUpdate(email: String): EmailVerification? = emailVerificationRepository.findByEmailForUpdate(email)?.takeIf { it.email == email }

    internal fun generateCode(): String = secureRandom.nextInt(CODE_BOUND).toString().padStart(CODE_LENGTH, '0')

    private fun generateSignUpToken(): String {
        val bytes = ByteArray(SIGNUP_TOKEN_BYTES).also(secureRandom::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // 이메일을 섞어 해시한다. 같은 인증번호라도 이메일마다 다른 값이 저장된다.
    internal fun hashVerificationCode(email: String, code: String): String = sha256("$email:$code")

    internal fun hashToken(token: String): String = sha256(token)

    // MessageDigest는 스레드 안전하지 않으므로 호출마다 새로 만든다.
    private fun sha256(value: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))

    private fun constantTimeEquals(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    companion object {
        const val CODE_LENGTH = 6
        private const val CODE_BOUND = 1_000_000
        private const val SIGNUP_TOKEN_BYTES = 32
    }
}
