package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 바코드 스캔 결과")
data class ParcelKioskScanResponse(
    @field:Schema(description = "이번 스캔의 결과. ARRIVED(도착 처리함) / CLAIMER_REQUIRED(보관 중인 택배라 가져갈 사람의 QR이 필요함. 아직 아무것도 바뀌지 않음) / CLAIMED(수령 처리함)", example = "ARRIVED")
    val action: Action,
    @field:Schema(description = "처리한 뒤의 택배 정보. 수령 처리했으면 `claimedByName`이 가져간 사람이다.")
    val parcel: ParcelResponse,
) {
    enum class Action {
        ARRIVED,
        CLAIMER_REQUIRED,
        CLAIMED,
    }

    companion object {
        fun from(action: Action, parcel: Parcel, now: LocalDateTime): ParcelKioskScanResponse = ParcelKioskScanResponse(
            action = action,
            parcel = ParcelResponse.from(parcel, now),
        )
    }
}
