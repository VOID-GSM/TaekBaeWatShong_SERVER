package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.scheduling.annotation.Scheduled
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KioskAlertCleanupSchedulerTest {

    private val kioskAlertService: KioskAlertService = mock(KioskAlertService::class.java)
    private val scheduler = KioskAlertCleanupScheduler(kioskAlertService)

    // Mockito 매처·캡처는 null을 돌려줘 Kotlin non-null 파라미터에 바로 넘기면 NPE가 난다. 매처를 등록한 뒤 더미 값을 넘긴다.
    private fun anyTime(): LocalDateTime {
        ArgumentMatchers.any(LocalDateTime::class.java)
        return LocalDateTime.MIN
    }

    private fun captureTime(captor: ArgumentCaptor<LocalDateTime>): LocalDateTime {
        captor.capture()
        return LocalDateTime.MIN
    }

    private fun scheduled(): Scheduled = KioskAlertCleanupScheduler::class.java
        .getMethod("deleteExpiredAlerts")
        .getAnnotation(Scheduled::class.java)

    @Test
    fun `서버 OS 시간대가 아니라 KST 기준으로 실행된다`() {
        assertEquals(ServerTimeZone.ID, scheduled().zone)
    }

    @Test
    fun `주기는 kiosk alert cleanup-cron 설정을 읽고 기본값은 매시 정각이다`() {
        assertEquals("\${kiosk.alert.cleanup-cron:0 0 * * * *}", scheduled().cron)
    }

    @Test
    fun `현재 시각을 기준으로 서비스의 만료 삭제를 호출한다`() {
        `when`(kioskAlertService.deleteExpiredAlerts(anyTime())).thenReturn(2)
        val before = LocalDateTime.now()

        scheduler.deleteExpiredAlerts()

        val captor = ArgumentCaptor.forClass(LocalDateTime::class.java)
        verify(kioskAlertService).deleteExpiredAlerts(captureTime(captor))
        assertTrue(!captor.value.isBefore(before) && !captor.value.isAfter(LocalDateTime.now()))
    }

    @Test
    fun `서비스가 실패해도 예외가 스케줄러 밖으로 새지 않는다`() {
        `when`(kioskAlertService.deleteExpiredAlerts(anyTime()))
            .thenThrow(RuntimeException("DB 연결 실패"))

        assertDoesNotThrow { scheduler.deleteExpiredAlerts() }
    }
}
