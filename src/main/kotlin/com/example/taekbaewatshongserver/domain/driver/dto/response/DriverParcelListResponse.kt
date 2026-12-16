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
