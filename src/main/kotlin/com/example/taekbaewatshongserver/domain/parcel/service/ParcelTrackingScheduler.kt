package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.LocalDateTime

/**
 * 도착 전 택배의 배송 단계를 주기적으로 조회한다.
 * 외부 호출 동안 DB 트랜잭션을 잡지 않도록, 조회가 끝난 뒤 한 건씩 [ParcelService.applyDeliveryStage]로 반영한다.
 */
@Component
class ParcelTrackingScheduler(
    private val parcelRepository: ParcelRepository,
    private val trackingService: SmartTaekbaeTrackingService,
    private val parcelService: ParcelService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${parcel.tracking.cron:0 0 12,18 * * *}", zone = ServerTimeZone.ID)
    fun updateDeliveryStages() {
        if (!trackingService.isConfigured) return

        val parcels = parcelRepository.findAllByStatusAndCreatedAtGreaterThanEqualOrderByIdAsc(
            status = ParcelStatus.PENDING,
            createdAt = LocalDateTime.now().minusDays(TRACKING_DAYS),
        )

        for (parcel in parcels) {
            try {
                when (val result = trackingService.track(parcel.deliveryCompany, parcel.invoiceNumber)) {
                    is TrackingResult.Found -> result.stage?.let { parcelService.applyDeliveryStage(parcel.id, it) }
                    is TrackingResult.Unavailable -> if (result.affectsAll) {
                        log.warn("[배송 조회] 남은 택배도 조회할 수 없어 이번 회차를 중단합니다.")
                        return
                    }
                    TrackingResult.InvalidInvoice -> Unit
                }
            } catch (e: Exception) {
                log.error("[배송 조회] 반영 실패 | parcelId: {}", parcel.id, e)
            }
        }
    }

    companion object {
        // 끝내 도착하지 않는 택배가 조회 사용량을 계속 쓰지 않게 한다.
        private const val TRACKING_DAYS = 30L
    }
}
