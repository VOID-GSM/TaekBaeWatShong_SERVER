package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 수령 QR 확인 결과")
data class KioskClaimerScanResponse(
    @field:Schema(description = "수령자 세션 토큰. 이후 조회·회수 요청의 `X-Kiosk-Session` 헤더에 담는다.", example = "q1Yb3Zl0m2y8...")
    val sessionToken: String,
    @field:Schema(description = "세션 만료 시각. 세션으로 요청할 때마다 그 시각부터 3분으로 연장된다.", example = "2026-12-21T10:03:00")
    val expiresAt: LocalDateTime,
    val claimer: ClaimerDetail,
    @field:Schema(description = "지금 가져갈 수 있는 택배 수(본인 택배 + 대리 수령 지정된 택배)", example = "2")
    val claimableCount: Long,
) {
    @Schema(description = "QR을 보여 준 사람")
    data class ClaimerDetail(
        @field:Schema(description = "사용자 ID", example = "5")
        val userId: Long,
        @field:Schema(description = "이름", example = "홍길동")
        val name: String,
    )

    companion object {
        fun of(session: KioskSessionService.IssuedKioskSession, claimer: User, claimableCount: Long): KioskClaimerScanResponse = KioskClaimerScanResponse(
            sessionToken = session.token,
            expiresAt = session.session.expiresAt,
            claimer = ClaimerDetail(userId = requireNotNull(claimer.id), name = claimer.name),
            claimableCount = claimableCount,
        )
    }
}
