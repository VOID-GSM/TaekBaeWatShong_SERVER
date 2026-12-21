package com.example.taekbaewatshongserver.domain.kiosk.dto.request

import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

@Schema(description = "키오스크 일괄 회수 요청")
data class KioskClaimRequest(
    @field:ArraySchema(
        arraySchema = Schema(description = "가져갈 택배 ID. `GET /parcel/kiosk/claimable`의 `parcelId`. 1~50개, 중복은 한 번만 처리한다."),
        schema = Schema(example = "10"),
    )
    @field:Size(min = 1, max = KioskClaimRequest.MAX_PARCELS, message = "택배는 1개 이상 50개 이하로 선택해 주세요.")
    val parcelIds: List<Long>,
) {
    companion object {
        const val MAX_PARCELS = 50
    }
}
