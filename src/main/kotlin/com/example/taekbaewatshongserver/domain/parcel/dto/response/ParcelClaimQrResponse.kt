package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.global.qr.QrImageGenerator
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Duration

@Schema(description = "개인 수령 QR")
data class ParcelClaimQrResponse(
    @field:Schema(description = "QR 코드에 담긴 토큰 값", example = "8d3c2f4e-1b6a-4c7d-9e0f-2a3b4c5d6e7f")
    val qrToken: String,
    @field:Schema(description = "QR 이미지 (300×300 PNG, data URL)", example = "data:image/png;base64,iVBORw0KGgo...")
    val qrImageUrl: String,
    @field:Schema(description = "만료까지 남은 시간(초). 기기 시계와 상관없이 이 값으로 다음 발급 시점을 정한다.", example = "300")
    val expiresInSeconds: Long,
) {
    companion object {
        fun of(qrToken: String, validity: Duration): ParcelClaimQrResponse = ParcelClaimQrResponse(
            qrToken = qrToken,
            qrImageUrl = QrImageGenerator.toDataUrl(qrToken),
            expiresInSeconds = validity.seconds,
        )
    }
}
