package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 미스캔 의심 기록")
data class KioskAlertResponse(
    @field:Schema(description = "기록 ID. 사진은 `GET /parcel/kiosk/alerts/{id}/image`로 받는다.", example = "3")
    val id: Long,
    @field:Schema(description = "키오스크가 사진을 찍은 시각 (서버 시간 기준)", example = "2026-12-16T14:30:00")
    val occurredAt: LocalDateTime,
    @field:Schema(description = "서버가 기록을 받은 시각", example = "2026-12-16T14:30:02.123456")
    val createdAt: LocalDateTime,
) {
    companion object {
        fun from(alert: KioskAlert): KioskAlertResponse = KioskAlertResponse(
            id = alert.id,
            occurredAt = alert.occurredAt,
            createdAt = alert.createdAt,
        )
    }
}
