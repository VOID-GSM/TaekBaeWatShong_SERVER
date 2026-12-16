package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.LocalDateTime

@Component
class KioskAlertCleanupScheduler(
    private val kioskAlertService: KioskAlertService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kiosk.alert.cleanup-cron:0 0 * * * *}", zone = ServerTimeZone.ID)
    fun deleteExpiredAlerts() {
        try {
            val deletedCount = kioskAlertService.deleteExpiredAlerts(LocalDateTime.now())
            if (deletedCount > 0) {
                log.info("[키오스크 기록 정리] 7일 지난 기록 {}건 삭제", deletedCount)
            }
        } catch (e: Exception) {
            log.error("[키오스크 기록 정리 실패] 다음 주기에 다시 시도합니다.", e)
        }
    }
}
