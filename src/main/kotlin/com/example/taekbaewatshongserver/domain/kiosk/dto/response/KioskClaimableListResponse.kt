package com.example.taekbaewatshongserver.domain.kiosk.dto.response

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "키오스크 세션 사용자가 가져갈 수 있는 택배 목록")
data class KioskClaimableListResponse(
    val parcels: List<ClaimableParcel>,
) {
    @Schema(description = "가져갈 수 있는 택배. 키오스크 화면은 여러 사람이 볼 수 있으므로 운송장 번호는 뒷 4자리만 준다.")
    data class ClaimableParcel(
        @field:Schema(description = "택배 ID. 회수 요청에 쓴다.", example = "10")
        val parcelId: Long,
        @field:Schema(description = "뒷 4자리만 남긴 운송장 번호", example = "********9012")
        val maskedInvoiceNumber: String,
        @field:Schema(description = "택배사", example = "CJ대한통운")
        val deliveryCompany: String,
        @field:Schema(description = "상품명(별칭)", example = "운동화")
        val alias: String,
        @field:Schema(description = "보관 구역. 아직 정하지 않았으면 null", example = "A")
        val zone: Zone?,
        @field:Schema(description = "도착 시각", example = "2026-12-21T10:01:00")
        val arrivedAt: LocalDateTime?,
        @field:Schema(description = "택배 주인 이름", example = "홍길동")
        val ownerName: String,
        @field:Schema(description = "주인이 이 사람을 대리 수령인으로 지정해서 가져갈 수 있는 택배인지 여부", example = "false")
        val delegated: Boolean,
    ) {
        companion object {
            fun of(parcel: Parcel, claimer: User): ClaimableParcel = ClaimableParcel(
                parcelId = parcel.id,
                maskedInvoiceNumber = mask(parcel.invoiceNumber),
                deliveryCompany = parcel.deliveryCompany,
                alias = parcel.alias,
                zone = parcel.zone,
                arrivedAt = parcel.arrivedAt,
                ownerName = parcel.owner.name,
                delegated = parcel.owner.id != claimer.id,
            )

            // 4자리 이하면 뒷자리를 보여 주면 전체가 드러나므로 모두 가린다.
            internal fun mask(invoiceNumber: String): String {
                if (invoiceNumber.length <= VISIBLE_DIGITS) return "*".repeat(invoiceNumber.length)
                return "*".repeat(invoiceNumber.length - VISIBLE_DIGITS) + invoiceNumber.takeLast(VISIBLE_DIGITS)
            }

            private const val VISIBLE_DIGITS = 4
        }
    }

    companion object {
        fun of(parcels: List<Parcel>, claimer: User): KioskClaimableListResponse = KioskClaimableListResponse(parcels = parcels.map { ClaimableParcel.of(it, claimer) })
    }
}
