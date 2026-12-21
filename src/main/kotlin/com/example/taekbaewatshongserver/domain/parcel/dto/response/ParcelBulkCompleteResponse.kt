package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "택배 일괄 도착 처리 결과. 일부가 실패해도 나머지는 처리된다. 두 목록 모두 요청 순서가 아니다.")
data class ParcelBulkCompleteResponse(
    @field:Schema(description = "도착 처리한 택배. 운송장 번호 순")
    val arrived: List<ArrivedParcel>,
    @field:Schema(description = "처리하지 못한 운송장 번호와 사유. 빈 운송장 번호가 먼저 오고, 나머지는 운송장 번호 순")
    val failed: List<FailedInvoice>,
) {
    @Schema(description = "도착 처리한 택배")
    data class ArrivedParcel(
        @field:Schema(description = "택배 ID", example = "1")
        val id: Long,
        @field:Schema(description = "운송장 번호 (공백·하이픈을 지운 값)", example = "123456789012")
        val invoiceNumber: String,
        @field:Schema(description = "상품명(별칭)", example = "운동화")
        val alias: String,
        @field:Schema(description = "보관 구역. 배정되지 않았으면 null", example = "A")
        val zone: Zone?,
        @field:Schema(description = "도착 시각. 택배사 배송 완료로 먼저 도착한 택배는 그때의 시각이다.", example = "2026-11-09T14:30:00")
        val arrivedAt: LocalDateTime?,
    ) {
        companion object {
            fun from(parcel: Parcel): ArrivedParcel = ArrivedParcel(
                id = parcel.id,
                invoiceNumber = parcel.invoiceNumber,
                alias = parcel.alias,
                zone = parcel.zone,
                arrivedAt = parcel.arrivedAt,
            )
        }
    }

    @Schema(description = "처리하지 못한 운송장 번호")
    data class FailedInvoice(
        @field:Schema(description = "운송장 번호. 공백·하이픈을 지운 값이다. INVALID_INVOICE면 보낸 값 그대로이고(null이었으면 빈 문자열), 같은 값을 여러 번 보냈으면 그만큼 담긴다.", example = "123456789012")
        val invoiceNumber: String,
        @field:Schema(description = "실패 사유. INVALID_INVOICE(빈 운송장 번호) / NOT_FOUND(등록되지 않은 운송장) / INVALID_STATUS(이미 스캔했거나 수령함) / LOCK_CONFLICT(다른 요청이 같은 택배를 처리하는 중이라 잠금을 얻지 못함. 다시 시도하면 된다)", example = "INVALID_STATUS")
        val reason: Reason,
        @field:Schema(description = "사유 문구", example = "도착 대기(PENDING) 상태의 택배만 스캔 완료할 수 있습니다. (현재 상태: CLAIMED)")
        val message: String,
    )

    enum class Reason {
        INVALID_INVOICE, // 빈 운송장 번호
        NOT_FOUND, // 등록되지 않은 운송장
        INVALID_STATUS, // 이미 스캔했거나 수령함
        LOCK_CONFLICT, // 다른 요청이 같은 택배를 잠그고 있어 기다리다 실패함
    }
}
