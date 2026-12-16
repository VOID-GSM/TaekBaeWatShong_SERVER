package com.example.taekbaewatshongserver.domain.kiosk.entity

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KioskAlertTest {

    private val now = LocalDateTime.of(2026, 12, 16, 14, 30, 0)

    @Test
    fun `보관 기준 시각은 지금으로부터 정확히 7일 전이다`() {
        assertEquals(LocalDateTime.of(2026, 12, 9, 14, 30, 0), KioskAlert.retentionCutoff(now))
    }

    @Test
    fun `정확히 7일 전에 찍힌 기록은 아직 만료가 아니다`() {
        val alert = KioskAlert(occurredAt = now.minusDays(7))

        assertFalse(alert.isExpired(now))
    }

    @Test
    fun `7일하고 1나노초 전에 찍힌 기록은 만료다`() {
        val alert = KioskAlert(occurredAt = now.minusDays(7).minusNanos(1))

        assertTrue(alert.isExpired(now))
    }

    @Test
    fun `방금 찍힌 기록은 만료가 아니다`() {
        assertFalse(KioskAlert(occurredAt = now).isExpired(now))
    }

    @Test
    fun `기록 엔티티에는 사진 연관 필드가 없어 목록 조회가 사진 바이트를 읽지 않는다`() {
        assertTrue(KioskAlert::class.java.declaredFields.none { it.type == KioskAlertImage::class.java })
    }
}
