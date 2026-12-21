package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 택배기사 QR 확인 결과")
data class KioskDriverScanResponse(
    @field:Schema(description = "기사 세션 토큰. 이후 도착 처리 요청의 `X-Kiosk-Session` 헤더에 담는다.", example = "q1Yb3Zl0m2y8...")
    val sessionToken: String,
    @field:Schema(description = "세션 만료 시각. 세션으로 요청할 때마다 그 시각부터 3분으로 연장된다.", example = "2026-12-21T10:03:00")
    val expiresAt: LocalDateTime,
    val driver: DriverDetail,
    @field:Schema(description = "스캔 시각", example = "2026-12-21T10:00:00")
    val scannedAt: LocalDateTime,
) {
    @Schema(description = "확인된 택배기사")
    data class DriverDetail(
        @field:Schema(description = "택배기사 ID", example = "1")
        val driverId: Long,
        @field:Schema(description = "택배기사 이름", example = "김택배")
        val driverName: String,
        @field:Schema(description = "소속 택배사", example = "CJ대한통운")
        val deliveryCompany: String,
    )

    companion object {
        fun from(log: DriverScanLog, session: KioskSessionService.IssuedKioskSession): KioskDriverScanResponse = KioskDriverScanResponse(
            sessionToken = session.token,
            expiresAt = session.session.expiresAt,
            driver = DriverDetail(
                driverId = log.driver.id,
                driverName = log.driver.driverName,
                deliveryCompany = log.driver.deliveryCompany,
            ),
            scannedAt = log.scannedAt,
        )
    }
}
