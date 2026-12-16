package com.example.taekbaewatshongserver.domain.kiosk.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.Duration
import java.time.LocalDateTime

// 사진 바이트는 KioskAlertImage(별도 테이블)에 둔다. 목록 조회가 BLOB을 읽지 않도록 이쪽에는 이미지 연관을 두지 않는다.
@Entity
@Table(
    name = "kiosk_alerts",
    indexes = [Index(name = "idx_kiosk_alerts_occurred_at", columnList = "occurred_at, id")],
)
class KioskAlert(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false, updatable = false)
    val occurredAt: LocalDateTime,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    fun isExpired(now: LocalDateTime): Boolean = occurredAt.isBefore(retentionCutoff(now))

    companion object {
        const val RETENTION_DAYS = 7L
        val MAX_FUTURE_SKEW: Duration = Duration.ofMinutes(5)

        fun retentionCutoff(now: LocalDateTime): LocalDateTime = now.minusDays(RETENTION_DAYS)
    }
}
