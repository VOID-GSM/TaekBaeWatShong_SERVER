package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.LocalDateTime

@Component
class KioskSessionCleanupScheduler(
    private val kioskSessionService: KioskSessionService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 만료된 세션은 조회 때 이미 거부되므로, 이 정리는 남은 행을 지우는 것뿐이다.
    @Scheduled(cron = "\${kiosk.session.cleanup-cron:0 */10 * * * *}", zone = ServerTimeZone.ID)
    fun deleteExpiredSessions() {
        try {
            val deletedCount = kioskSessionService.deleteExpiredSessions(LocalDateTime.now())
            if (deletedCount > 0) {
                log.info("[키오스크 세션 정리] 만료된 세션 {}건 삭제", deletedCount)
            }
        } catch (e: Exception) {
            log.error("[키오스크 세션 정리 실패] 다음 주기에 다시 시도합니다.", e)
        }
    }
}
