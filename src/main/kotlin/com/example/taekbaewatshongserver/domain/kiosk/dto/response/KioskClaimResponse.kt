package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 일괄 회수 결과. 일부가 실패해도 나머지는 회수된다.")
data class KioskClaimResponse(
    val claimed: List<Claimed>,
    val failed: List<Failed>,
) {
    @Schema(description = "회수된 택배")
    data class Claimed(
        @field:Schema(description = "택배 ID", example = "10")
        val parcelId: Long,
        @field:Schema(description = "회수 시각", example = "2026-12-21T10:02:00")
        val claimedAt: LocalDateTime,
    )

    @Schema(description = "회수하지 못한 택배")
    data class Failed(
        @field:Schema(description = "택배 ID", example = "11")
        val parcelId: Long,
        @field:Schema(description = "실패 사유")
        val reason: Reason,
    )

    enum class Reason {
        NOT_FOUND, // 없는 택배
        NOT_ALLOWED, // 세션 사용자의 택배도, 대리 수령 지정된 택배도 아님
        INVALID_STATUS, // 도착(ARRIVED) 상태가 아님 (이미 회수됨 등)
    }
}
