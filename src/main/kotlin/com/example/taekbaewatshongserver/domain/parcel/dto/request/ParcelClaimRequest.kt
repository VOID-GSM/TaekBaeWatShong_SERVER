package com.example.taekbaewatshongserver.domain.parcel.dto.request

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "택배 수령 처리 요청")
data class ParcelClaimRequest(
    @field:Schema(
        description = "앱에서 카메라로 읽은 운송장 바코드 값. 공백과 하이픈은 서버가 지우고 비교한다.",
        example = "123456789012",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val invoiceNumber: String,
)
