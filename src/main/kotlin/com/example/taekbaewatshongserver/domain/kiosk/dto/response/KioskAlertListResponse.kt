package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "최근 7일 키오스크 미스캔 의심 기록 목록")
data class KioskAlertListResponse(
    @field:Schema(description = "기록 목록 (촬영 시각 최신순, 같으면 ID 큰 순)")
    val alerts: List<KioskAlertResponse>,
) {
    companion object {
        fun from(alerts: List<KioskAlert>): KioskAlertListResponse = KioskAlertListResponse(
            alerts = alerts.map { KioskAlertResponse.from(it) },
        )
    }
}
