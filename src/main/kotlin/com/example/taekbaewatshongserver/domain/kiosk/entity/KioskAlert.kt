package com.example.taekbaewatshongserver.domain.kiosk.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Duration
import java.time.LocalDateTime

// 사진 바이트는 KioskAlertImage(별도 테이블)에 둔다. 목록 조회가 BLOB을 읽지 않도록 이쪽에는 이미지 연관을 두지 않는다.
@Entity
@Table(
    name = "kiosk_alerts",
    indexes = [Index(name = "idx_kiosk_alerts_occurred_at", columnList = "occurred_at, id")],
    uniqueConstraints = [UniqueConstraint(name = "uk_kiosk_alerts_event_id", columnNames = ["event_id"])],
)
class KioskAlert(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false, updatable = false)
    val occurredAt: LocalDateTime,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),

    // 키오스크가 사건마다 만든 ID. 응답을 못 받고 다시 보낸 요청을 같은 기록으로 묶는다. 보내지 않은 기록(기존 행 포함)은 null이다.
    @Column(length = KioskAlert.MAX_EVENT_ID_LENGTH, updatable = false)
    val eventId: String? = null,
) {
    fun isExpired(now: LocalDateTime): Boolean = occurredAt.isBefore(retentionCutoff(now))

    companion object {
        const val RETENTION_DAYS = 7L
        const val MAX_EVENT_ID_LENGTH = 64
        val MAX_FUTURE_SKEW: Duration = Duration.ofMinutes(5)

        fun retentionCutoff(now: LocalDateTime): LocalDateTime = now.minusDays(RETENTION_DAYS)
    }
}
