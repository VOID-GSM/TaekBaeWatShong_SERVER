package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "택배 정보")
data class ParcelResponse(
    @field:Schema(description = "택배 ID", example = "1")
    val id: Long,
    @field:Schema(description = "택배사 이름", example = "CJ대한통운")
    val deliveryCompany: String,
    @field:Schema(description = "운송장 번호", example = "123456789012")
    val invoiceNumber: String,
    @field:Schema(description = "택배 별칭", example = "운동화")
    val alias: String,
    @field:Schema(description = "택배 주인 이름", example = "홍길동")
    val ownerName: String? = null,
    @field:Schema(description = "보관 구역 (미배정이면 null)", example = "A")
    val zone: Zone? = null,
    @field:Schema(description = "택배 상태. PENDING(도착 예정) / ARRIVED(도착 완료) / CLAIMED(수령 완료)", example = "ARRIVED")
    val status: ParcelStatus,
    @field:Schema(
        description = "배송 진행 단계. PREPARING(배송 준비 중) / COLLECTED(집화 완료) / IN_TRANSIT(배송 중) / AT_BRANCH(지점 도착) / " +
            "OUT_FOR_DELIVERY(배송 출발) / DELIVERED(배송 완료). 도착 처리된 택배는 항상 DELIVERED이고, 조회된 정보가 없으면 null",
        example = "DELIVERED",
    )
    val deliveryStage: DeliveryStage?,
    @field:Schema(description = "도착 처리 시각 (도착 전이면 null)", example = "2026-11-09T14:30:00")
    val arrivedAt: LocalDateTime? = null,
    @field:Schema(description = "수령 시각 (수령 전이면 null)")
    val claimedAt: LocalDateTime? = null,
    @field:Schema(description = "주인이 지정한 대리 수령인 이름 (없으면 null)", example = "김철수")
    val delegateName: String? = null,
    @field:Schema(description = "실제로 가져간 사람 이름. 대리 수령이면 주인과 다르다. 수령 전이거나 수령자를 기록하기 전에 수령한 택배면 null", example = "김철수")
    val claimedByName: String? = null,
    @field:Schema(
        description = "도착 후 찾아가지 않은 일수. 날짜가 아니라 도착 후 흐른 24시간 단위로 센다(23:50 도착이면 다음 날 23:50부터 1). " +
            "응답을 만든 시점의 서버 시각으로 계산한다. ARRIVED가 아니면 0",
        example = "2",
    )
    val unclaimedDays: Int,
    @field:Schema(
        description = "도착 후 흐른 시간(초). 응답을 만든 시점의 서버 시각으로 계산한다. ARRIVED가 아니면 null",
        example = "97200",
    )
    val elapsedSeconds: Long?,
    @field:Schema(description = "방치 여부 (서버 시각으로 도착 후 24시간 이상 지난 ARRIVED 택배, 즉 unclaimedDays가 1 이상이면 true)", example = "true")
    val isOverdue: Boolean,
    @field:Schema(description = "등록 시각", example = "2026-11-07T09:00:00")
    val createdAt: LocalDateTime,
) {
    companion object {
        fun from(parcel: Parcel, now: LocalDateTime): ParcelResponse = ParcelResponse(
            id = parcel.id,
            deliveryCompany = parcel.deliveryCompany,
            invoiceNumber = parcel.invoiceNumber,
            alias = parcel.alias,
            ownerName = parcel.owner.name,
            zone = parcel.zone,
            status = parcel.status,
            deliveryStage = parcel.currentDeliveryStage,
            arrivedAt = parcel.arrivedAt,
            claimedAt = parcel.claimedAt,
            delegateName = parcel.delegate?.name,
            claimedByName = parcel.claimedBy?.name,
            unclaimedDays = parcel.unclaimedDays(now),
            elapsedSeconds = parcel.elapsedSeconds(now),
            isOverdue = parcel.isOverdue(now),
            createdAt = parcel.createdAt,
        )
    }
}
