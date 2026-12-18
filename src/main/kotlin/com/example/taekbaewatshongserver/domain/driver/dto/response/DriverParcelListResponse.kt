package com.example.taekbaewatshongserver.domain.driver.dto.response

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "택배기사가 가져온 것으로 보이는, 도착 스캔이 필요한 택배 목록")
data class DriverParcelListResponse(
    @field:Schema(description = "택배기사 ID", example = "1")
    val driverId: Long,
    @field:Schema(description = "택배기사 이름", example = "김택배")
    val driverName: String,
    @field:Schema(description = "소속 택배사", example = "CJ대한통운")
    val deliveryCompany: String,
    @field:Schema(description = "도착 스캔이 필요한 택배. 등록 오래된 순")
    val parcels: List<DriverParcelDetail>,
) {
    @Schema(description = "도착 스캔이 필요한 택배")
    data class DriverParcelDetail(
        @field:Schema(description = "택배 ID", example = "1")
        val id: Long,
        @field:Schema(description = "주문자(택배 주인) 이름", example = "이학생")
        val ownerName: String,
        @field:Schema(description = "상품명(별칭)", example = "운동화")
        val alias: String,
        @field:Schema(description = "운송장 번호", example = "123456789012")
        val invoiceNumber: String,
        @field:Schema(description = "등록할 때 입력한 택배사 이름", example = "CJ")
        val deliveryCompany: String,
        @field:Schema(description = "택배 상태. PENDING이거나, 택배사 배송 완료로 자동 도착한 ARRIVED", example = "PENDING")
        val status: ParcelStatus,
        @field:Schema(description = "진행 단계. 택배사에 배송 정보가 아직 없으면 null")
        val deliveryStage: DeliveryStage?,
        @field:Schema(description = "택배사 배송 완료로 자동 도착했지만 아직 스캔하지 않은 택배인지 여부", example = "false")
        val isAwaitingScan: Boolean,
        @field:Schema(
            description = "화면에서 기본으로 선택해 둘 택배인지 여부. 택배사 기준으로 지점 도착(AT_BRANCH) 이후이거나 배송 정보가 없는 택배면 true. " +
                "배송 단계는 하루 두 번(12시·18시)만 갱신되어 실제보다 늦을 수 있으므로 false인 택배도 목록에서 빼지 않는다. 기사가 실제로 가져온 택배인지는 화면에서 확인해야 한다.",
            example = "true",
        )
        val isSuggested: Boolean,
        @field:Schema(description = "등록 시각", example = "2026-11-09T14:30:00")
        val createdAt: LocalDateTime,
    ) {
        companion object {
            fun from(parcel: Parcel): DriverParcelDetail = DriverParcelDetail(
                id = parcel.id,
                ownerName = parcel.owner.name,
                alias = parcel.alias,
                invoiceNumber = parcel.invoiceNumber,
                deliveryCompany = parcel.deliveryCompany,
                status = parcel.status,
                deliveryStage = parcel.currentDeliveryStage,
                isAwaitingScan = parcel.isAwaitingScan,
                // 자동 도착한 택배는 배송 단계가 DELIVERED라 함께 true가 된다.
                isSuggested = parcel.currentDeliveryStage.let { it == null || it.level >= DeliveryStage.AT_BRANCH.level },
                createdAt = parcel.createdAt,
            )
        }
    }

    companion object {
        fun of(driver: Driver, parcels: List<Parcel>): DriverParcelListResponse = DriverParcelListResponse(
            driverId = driver.id,
            driverName = driver.driverName,
            deliveryCompany = driver.deliveryCompany,
            parcels = parcels.map { DriverParcelDetail.from(it) },
        )
    }
}
