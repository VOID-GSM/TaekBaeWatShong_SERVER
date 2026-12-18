package com.example.taekbaewatshongserver.domain.parcel.dto.request

import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank

@Schema(description = "택배 도착 처리 요청")
data class ParcelCompleteRequest(
    @field:Schema(description = "스캔한 운송장 번호. 공백·하이픈·보이지 않는 문자는 서버가 지우고 비교한다.", example = "123456789012", requiredMode = Schema.RequiredMode.REQUIRED)
    @field:NotBlank(message = "운송장 번호를 입력해 주세요.")
    val invoiceNumber: String,
    @field:Schema(description = "함께 배정할 보관 구역 (선택). A~F", example = "A")
    val zone: Zone? = null,
)
