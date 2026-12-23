package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationSendResponse
import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import com.example.taekbaewatshongserver.domain.auth.repository.EmailVerificationRepository
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.HexFormat

@Service
@Transactional(readOnly = true)
class EmailVerificationService(
    private val emailVerificationRepository: EmailVerificationRepository,
    private val userRepository: UserRepository,
    private val verificationMailSender: VerificationMailSender,
) {

    private val secureRandom = SecureRandom()

    // 메일 발송이 실패하면 예외로 트랜잭션이 롤백되어, 받지 못한 인증번호 때문에 재발송 대기가 걸리지 않는다.
    @Transactional
    fun send(email: String): EmailVerificationSendResponse {
        if (userRepository.existsByEmail(email)) {
            throw EmailVerificationException.AlreadyRegistered()
        }
        val now = LocalDateTime.now()
        val code = generateCode()
        val existing = emailVerificationRepository.findByEmailForUpdate(email)
        if (existing == null) {
            try {
                emailVerificationRepository.saveAndFlush(EmailVerification(email = email, codeHash = hash(email, code), sentAt = now))
            } catch (e: DataIntegrityViolationException) {
                // 같은 이메일로 동시에 처음 요청한 경우. 먼저 저장된 요청이 메일을 보낸다.
                throw EmailVerificationException.ResendTooSoon()
            }
        } else {
            if (!existing.canResend(now)) {
                throw EmailVerificationException.ResendTooSoon()
            }
            existing.reissue(hash(email, code), now)
        }

        verificationMailSender.sendCode(email, code)
        return EmailVerificationSendResponse(
            expiresInSeconds = EmailVerification.CODE_VALIDITY.seconds,
            resendAvailableInSeconds = EmailVerification.RESEND_COOLDOWN.seconds,
        )
    }

    // 틀린 횟수는 예외로 끝나도 남아야 한다. noRollbackFor가 없으면 실패 기록이 롤백되어 무제한으로 시도할 수 있다.
    @Transactional(noRollbackFor = [EmailVerificationException.CodeMismatch::class])
    fun confirm(email: String, code: String) {
        val now = LocalDateTime.now()
        val verification = emailVerificationRepository.findByEmailForUpdate(email)
            ?: throw EmailVerificationException.NotRequested()
        val matches = MessageDigest.isEqual(
            verification.codeHash.toByteArray(Charsets.UTF_8),
            hash(email, code).toByteArray(Charsets.UTF_8),
        )

        // 이미 확인한 인증번호를 다시 보내면(응답 유실 후 재시도) 그대로 성공으로 본다.
        if (verification.verifiedAt != null && matches) return
        if (verification.hasExhaustedAttempts) throw EmailVerificationException.TooManyAttempts()
        if (verification.isCodeExpired(now)) throw EmailVerificationException.Expired()
        if (!matches) {
            verification.recordFailedAttempt()
            throw EmailVerificationException.CodeMismatch()
        }
        verification.markVerified(now)
    }

    /** 회원가입 트랜잭션 안에서 부른다. 인증을 마친 지 30분이 지나지 않은 이메일만 통과시키고, 인증 기록을 지운다. */
    @Transactional
    fun consumeForSignUp(email: String) {
        val verification = emailVerificationRepository.findByEmailForUpdate(email)
        if (verification == null || !verification.isVerifiedForSignUp(LocalDateTime.now())) {
            throw EmailVerificationException.NotVerified()
        }
        emailVerificationRepository.delete(verification)
    }

    internal fun generateCode(): String = secureRandom.nextInt(CODE_BOUND).toString().padStart(CODE_LENGTH, '0')

    // 이메일을 섞어 해시한다. 같은 인증번호라도 이메일마다 다른 값이 저장된다.
    // MessageDigest는 스레드 안전하지 않으므로 호출마다 새로 만든다.
    internal fun hash(email: String, code: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("${email.lowercase()}:$code".toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }

    companion object {
        const val CODE_LENGTH = 6
        private const val CODE_BOUND = 1_000_000
    }
}
