package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "저장된 키오스크 미스캔 의심 기록")
data class KioskAlertCreateResponse(
    @field:Schema(description = "기록 ID. 사진은 `GET /parcel/kiosk/alerts/{id}/image`로 받는다.", example = "1")
    val id: Long,
) {
    companion object {
        fun from(alert: KioskAlert): KioskAlertCreateResponse = KioskAlertCreateResponse(
            id = alert.id,
        )
    }
}
