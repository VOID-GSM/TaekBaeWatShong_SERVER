package com.example.taekbaewatshongserver.domain.parcel.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank

@Schema(description = "택배 수령 처리 요청")
data class ParcelClaimRequest(
    @field:Schema(
        description = "앱에서 카메라로 읽은 운송장 바코드 값. 공백·하이픈·보이지 않는 문자는 서버가 지우고 비교한다.",
        example = "123456789012",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    @field:NotBlank(message = "운송장 번호를 입력해 주세요.")
    val invoiceNumber: String,
)
