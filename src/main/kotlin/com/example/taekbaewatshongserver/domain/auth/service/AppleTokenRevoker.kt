package com.example.taekbaewatshongserver.domain.auth.service

import com.example.taekbaewatshongserver.global.security.oauth.AppleRevokeClient
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 탈퇴한 Apple 계정의 토큰을 Apple에 폐기 요청한다.
 *
 * 탈퇴가 커밋된 뒤 별도 스레드에서 한 번 시도하고, 실패한 것은 [retryPending]이 주기적으로 다시 시도한다.
 * Apple 호출은 DB 트랜잭션 밖에서 하며, 실패해도 이미 끝난 탈퇴에는 영향이 없다.
 */
@Component
class AppleTokenRevoker(
    private val appleTokenService: AppleTokenService,
    private val appleRevokeClient: AppleRevokeClient,
    @Value("\${app.oauth2.apple.revoke-max-attempts}") private val maxAttempts: Int,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onRevokeRequested(event: AppleTokenRevokeRequestedEvent) {
        revoke(event.tokenId)
    }

    @Scheduled(cron = "\${app.oauth2.apple.revoke-retry-cron}", zone = "Asia/Seoul")
    fun retryPending() {
        val ids = appleTokenService.findPendingRevokeIds(maxAttempts)
        if (ids.isEmpty()) return
        log.info("[Apple 토큰 폐기 재시도] {}건", ids.size)
        // 한 건의 DB 오류(일시 장애, 비동기 폐기와 같은 행을 동시에 지움 등)로 이번 회차의 나머지 토큰을 건너뛰지 않는다.
        ids.forEach { tokenId ->
            try {
                revoke(tokenId)
            } catch (e: Exception) {
                log.warn("[Apple 토큰 폐기 재시도 실패] 다음 회차에 다시 시도합니다 | tokenId: {} | {}: {}", tokenId, e.javaClass.simpleName, e.message)
            }
        }
    }

    fun revoke(tokenId: Long) {
        val refreshToken = try {
            appleTokenService.pendingRefreshToken(tokenId) ?: return
        } catch (e: Exception) {
            // 암호화 키가 바뀌어 복호화하지 못하는 경우 등. 다시 시도해도 같으므로 실패 횟수만 올려 언젠가 멈추게 한다.
            log.error("[Apple 토큰 폐기 실패] 저장된 토큰을 읽지 못했습니다 | tokenId: {} | {}", tokenId, e.javaClass.name)
            recordFailure(tokenId)
            return
        }

        when (appleRevokeClient.revokeRefreshToken(refreshToken)) {
            AppleRevokeClient.Result.REVOKED, AppleRevokeClient.Result.ALREADY_INVALID -> {
                appleTokenService.markRevoked(tokenId)
                log.info("[Apple 토큰 폐기] 완료 | tokenId: {}", tokenId)
            }
            AppleRevokeClient.Result.FAILED -> recordFailure(tokenId)
        }
    }

    private fun recordFailure(tokenId: Long) {
        val attempts = appleTokenService.recordRevokeFailure(tokenId) ?: return
        if (attempts >= maxAttempts) {
            log.error("[Apple 토큰 폐기 중단] {}회 실패해 더 시도하지 않습니다. apple_tokens 행을 확인하세요 | tokenId: {}", attempts, tokenId)
        } else {
            log.warn("[Apple 토큰 폐기 실패] 다음 재시도에서 다시 시도합니다 | tokenId: {} | attempts: {}/{}", tokenId, attempts, maxAttempts)
        }
    }
}
