package com.example.taekbaewatshongserver.domain.parcel.dto.request

import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank

@Schema(description = "키오스크 바코드 스캔 요청")
data class ParcelKioskScanRequest(
    @field:Schema(description = "스캔한 운송장 번호. 공백·하이픈·보이지 않는 문자는 서버가 지우고 비교한다.", example = "123456789012", requiredMode = Schema.RequiredMode.REQUIRED)
    @field:NotBlank(message = "운송장 번호를 입력해 주세요.")
    val invoiceNumber: String,
    @field:Schema(description = "보관 구역 (선택). A~F. 도착 처리할 때만 쓰고, 수령 처리할 때는 무시한다.", example = "A")
    val zone: Zone? = null,
    @field:Schema(
        description = "가져가는 사람의 수령 QR 토큰 (`POST /parcel/claim-qr`로 발급). 응답이 CLAIMER_REQUIRED일 때 QR을 읽어 같은 운송장 번호와 함께 다시 보낸다.",
        example = "8d3c2f4e-1b6a-4c7d-9e0f-2a3b4c5d6e7f",
    )
    val claimerQrToken: String? = null,
)
