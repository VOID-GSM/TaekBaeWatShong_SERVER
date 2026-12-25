package com.example.taekbaewatshongserver.domain.auth.service

import com.example.taekbaewatshongserver.domain.auth.entity.AppleToken
import com.example.taekbaewatshongserver.domain.auth.repository.AppleTokenRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.oauth.AppleTokenCipher
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * Apple refresh token 저장과 폐기 대기열의 DB 쪽 처리. Apple 호출은 트랜잭션 밖의 [AppleTokenRevoker]가 한다.
 */
@Service
@Transactional(readOnly = true)
class AppleTokenService(
    private val appleTokenRepository: AppleTokenRepository,
    private val appleTokenCipher: AppleTokenCipher,
    private val eventPublisher: ApplicationEventPublisher,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Apple 로그인에서 받은 refresh token을 암호화해 저장한다. 이미 있으면 새 토큰으로 바꾼다.
     */
    @Transactional
    fun save(user: User, refreshToken: String) {
        val encrypted = appleTokenCipher.encrypt(refreshToken)
        val now = LocalDateTime.now()
        val existing = appleTokenRepository.findByUser(user)
        if (existing != null) {
            existing.replaceToken(encrypted, now)
            return
        }
        appleTokenRepository.save(AppleToken(user = user, encryptedRefreshToken = encrypted, updatedAt = now))
    }

    /**
     * 탈퇴 트랜잭션 안에서 부른다. 토큰을 폐기 대기로 표시하고, 커밋된 뒤 [AppleTokenRevoker]가 Apple을 부르도록 이벤트를 낸다.
     * 탈퇴가 롤백되면 표시와 이벤트도 함께 사라진다.
     *
     * Apple로 로그인한 적이 없는 계정은 아무것도 하지 않는다. 이 기능 이전에 로그인해 토큰이 저장되지 않은 Apple 계정은
     * 폐기할 수 없으므로 로그만 남기고 탈퇴를 막지 않는다(다음 Apple 로그인부터 저장된다).
     */
    @Transactional
    fun requestRevoke(user: User) {
        val token = appleTokenRepository.findByUser(user)
        if (token == null) {
            if (user.provider == AuthProvider.APPLE) {
                log.warn("[Apple 토큰 폐기 생략] 저장된 Apple 토큰이 없습니다(토큰 저장 전에 로그인한 계정) | userId: {}", user.id)
            }
            return
        }
        token.requestRevoke(LocalDateTime.now())
        eventPublisher.publishEvent(AppleTokenRevokeRequestedEvent(tokenId = token.id))
    }

    fun findPendingRevokeIds(maxAttempts: Int): List<Long> = appleTokenRepository.findAllByRevokeRequestedAtIsNotNullAndRevokeAttemptsLessThanOrderByIdAsc(maxAttempts).map { it.id }

    /**
     * 폐기 대기 중인 토큰의 평문. 없거나(이미 폐기됨) 대기 중이 아니면 null이다.
     */
    fun pendingRefreshToken(tokenId: Long): String? {
        val token = appleTokenRepository.findById(tokenId).orElse(null) ?: return null
        if (!token.isRevokeRequested) return null
        return appleTokenCipher.decrypt(token.encryptedRefreshToken)
    }

    @Transactional
    fun markRevoked(tokenId: Long) {
        appleTokenRepository.deleteById(tokenId)
    }

    /**
     * 실패 횟수를 하나 올리고 올린 값을 돌려준다.
     */
    @Transactional
    fun recordRevokeFailure(tokenId: Long): Int? {
        val token = appleTokenRepository.findById(tokenId).orElse(null) ?: return null
        token.recordRevokeFailure()
        return token.revokeAttempts
    }
}

data class AppleTokenRevokeRequestedEvent(val tokenId: Long)
