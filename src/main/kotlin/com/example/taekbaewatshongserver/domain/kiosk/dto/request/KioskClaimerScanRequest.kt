package com.example.taekbaewatshongserver.domain.kiosk.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank

@Schema(description = "키오스크 수령 QR 확인 요청")
data class KioskClaimerScanRequest(
    @field:Schema(
        description = "앱의 `POST /parcel/claim-qr`로 발급한 수령 QR 값",
        example = "3f2b8c1e-7a4d-4e1b-9c2a-5d6e7f809a1b",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    @field:NotBlank(message = "수령 QR(qrToken)을 입력해 주세요.")
    val qrToken: String,
)
