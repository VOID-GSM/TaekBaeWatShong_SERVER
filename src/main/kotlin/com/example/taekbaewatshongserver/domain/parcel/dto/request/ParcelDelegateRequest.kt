package com.example.taekbaewatshongserver.domain.parcel.dto.request

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "대리 수령인 지정 요청")
data class ParcelDelegateRequest(
    @field:Schema(description = "대리 수령인의 사용자 ID. `GET /parcel/delegate/candidates`로 찾는다.", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
    val userId: Long,
)
