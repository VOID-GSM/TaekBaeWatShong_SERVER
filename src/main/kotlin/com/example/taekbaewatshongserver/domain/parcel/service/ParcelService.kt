package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.request.*
import com.example.taekbaewatshongserver.domain.parcel.dto.response.*
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional(readOnly = true)
class ParcelService(
    private val parcelRepository: ParcelRepository,
    private val trackingService: SmartTaekbaeTrackingService,
    private val eventPublisher: ApplicationEventPublisher,
) {

    @Transactional
    fun registerParcel(user: User, request: ParcelRegisterRequest): ParcelResponse {
        val invoiceNumber = Parcel.normalizeInvoiceNumber(request.invoiceNumber)

        if (parcelRepository.existsByInvoiceNumber(invoiceNumber)) {
            throw ParcelException.Conflict("이미 등록된 운송장 번호입니다.")
        }

        val tracking = trackingService.track(request.deliveryCompany, invoiceNumber)
        if (tracking is TrackingResult.InvalidInvoice) {
            throw ParcelException.InvalidInvoice("유효하지 않은 운송장 번호이거나 조회할 수 없는 택배입니다.")
        }
        val stage = (tracking as? TrackingResult.Found)?.stage
        if (stage == DeliveryStage.DELIVERED) {
            throw ParcelException.Conflict("이미 도착 처리된 택배입니다.")
        }

        val alias = request.alias?.takeIf { it.isNotBlank() } ?: user.name

        val parcel = Parcel(
            deliveryCompany = request.deliveryCompany,
            invoiceNumber = invoiceNumber,
            alias = alias,
            owner = user,
            deliveryStage = stage,
        )

        return try {
            val savedParcel = parcelRepository.save(parcel)
            eventPublisher.publishEvent(ParcelRegisteredEvent(savedParcel.id))
            ParcelResponse.from(savedParcel, LocalDateTime.now())
        } catch (e: DataIntegrityViolationException) {
            throw ParcelException.Conflict("이미 등록된 운송장 번호입니다.")
        }
    }

    fun getAllParcels(status: ParcelStatus?): ParcelListResponse {
        val now = LocalDateTime.now()
        val threeDaysAgo = now.minusDays(3)

        val parcels = when (status) {
            ParcelStatus.CLAIMED -> parcelRepository.findClaimedParcelsWithinThreeDays(threeDaysAgo = threeDaysAgo)
            ParcelStatus.PENDING, ParcelStatus.ARRIVED -> parcelRepository.findAllByStatusOrderByCreatedAtDesc(status)
            null -> parcelRepository.findAllByOrderByCreatedAtDesc()
                .filter { it.status != ParcelStatus.CLAIMED || it.claimedAt?.isAfter(threeDaysAgo) == true }
        }

        return ParcelListResponse(parcels.map { ParcelResponse.from(it, now) })
    }

    fun getMyParcels(user: User, status: ParcelStatus?): ParcelListResponse {
        val now = LocalDateTime.now()
        val threeDaysAgo = now.minusDays(3)

        val parcels = when (status) {
            ParcelStatus.CLAIMED -> parcelRepository.findAllByOwnerAndStatusAndClaimedAtGreaterThanEqualOrderByCreatedAtDesc(
                owner = user,
                status = ParcelStatus.CLAIMED,
                claimedAt = threeDaysAgo,
            )
            else -> {
                val userParcels = parcelRepository.findAllByOwnerOrderByCreatedAtDesc(user)
                if (status != null) {
                    userParcels.filter { it.status == status }
                } else {
                    userParcels.filter { it.status != ParcelStatus.CLAIMED || it.claimedAt?.isAfter(threeDaysAgo) == true }
                }
            }
        }

        return ParcelListResponse(parcels.map { ParcelResponse.from(it, now) })
    }

    @Transactional
    fun completeParcelScan(request: ParcelCompleteRequest): ParcelResponse {
        val invoiceNumber = Parcel.normalizeInvoiceNumber(request.invoiceNumber)
        val parcel = parcelRepository.findByInvoiceNumberForUpdate(invoiceNumber)
            ?: throw ParcelException.NotFound("해당 운송장 번호의 택배를 찾을 수 없습니다. ($invoiceNumber)")

        if (parcel.isAwaitingScan) {
            // 도착 알림은 배송 완료가 조회됐을 때 이미 보냈으므로 구역이 바뀐 것만 알린다.
            val zoneChanged = request.zone != null && request.zone != parcel.zone
            parcel.confirmArrivalByScan(request.zone)
            if (zoneChanged) eventPublisher.publishEvent(ParcelZoneAssignedEvent(parcel.id))
        } else {
            parcel.markAsArrived(request.zone)
            eventPublisher.publishEvent(ParcelArrivedEvent(parcel.id))
        }

        return ParcelResponse.from(parcel, LocalDateTime.now())
    }

    /** 택배사에서 조회한 배송 단계를 반영한다. 조회하는 사이 도착 처리되거나 삭제된 택배는 건너뛴다. */
    @Transactional
    fun applyDeliveryStage(parcelId: Long, stage: DeliveryStage) {
        val parcel = parcelRepository.findByIdForUpdate(parcelId) ?: return

        if (parcel.updateDeliveryStage(stage)) {
            eventPublisher.publishEvent(ParcelArrivedEvent(parcel.id))
        }
    }

    fun getParcelsByZone(zoneParam: Zone?): ParcelZoneGroupResponse {
        val targetZones: List<Zone?> = if (zoneParam != null) {
            listOf(zoneParam)
        } else {
            Zone.entries.toList() + listOf(null)
        }

        val now = LocalDateTime.now()
        val arrivedParcels = parcelRepository.findAllByStatusOrderByCreatedAtDesc(ParcelStatus.ARRIVED)

        val zoneGroupDetails = targetZones.map { zone ->
            val zoneParcels = arrivedParcels.filter { it.zone == zone }

            ParcelZoneGroupResponse.ZoneGroupDetail(
                zone = zone,
                count = zoneParcels.size,
                parcels = zoneParcels.map { parcel ->
                    ParcelZoneGroupResponse.ParcelSimpleDetail(
                        id = parcel.id,
                        invoiceNumber = parcel.invoiceNumber,
                        alias = parcel.alias,
                        ownerName = parcel.owner.name,
                        arrivedAt = parcel.arrivedAt,
                        unclaimedDays = parcel.unclaimedDays,
                        elapsedSeconds = parcel.elapsedSeconds(now),
                        isOverdue = parcel.isOverdue(now),
                    )
                },
            )
        }

        return ParcelZoneGroupResponse(zoneGroupDetails)
    }

    fun getUnclaimedRanking(): ParcelUnclaimedRankingResponse {
        val now = LocalDateTime.now()
        val threshold = now.minusHours(Parcel.OVERDUE_HOURS)

        val parcels = parcelRepository.findTop3ByStatusAndArrivedAtLessThanEqualOrderByArrivedAtAscIdAsc(
            status = ParcelStatus.ARRIVED,
            arrivedAt = threshold,
        )

        return ParcelUnclaimedRankingResponse.from(parcels, now)
    }

    fun getZoneSummary(): ParcelZoneSummaryResponse {
        val counts = parcelRepository.countByStatusGroupByZone(ParcelStatus.ARRIVED)
            .associate { it.zone to it.count }

        return ParcelZoneSummaryResponse.from(counts)
    }

    @Transactional
    fun assignZone(parcelId: Long, request: ParcelZoneAssignRequest): ParcelZoneAssignResponse {
        val parcel = parcelRepository.findById(parcelId)
            .orElseThrow { ParcelException.NotFound("존재하지 않는 택배 ID입니다.") }

        parcel.updateZone(request.zone)

        if (parcel.status == ParcelStatus.ARRIVED) {
            eventPublisher.publishEvent(ParcelZoneAssignedEvent(parcel.id))
        }

        return ParcelZoneAssignResponse.from(parcel)
    }

    @Transactional
    fun claimParcel(user: User, request: ParcelClaimRequest): ParcelClaimResponse {
        val parcel = parcelRepository.findByInvoiceNumber(Parcel.normalizeInvoiceNumber(request.invoiceNumber))
            ?: throw ParcelException.NotFound("해당 운송장 번호의 택배를 찾을 수 없습니다.")

        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인의 택배만 회수 처리할 수 있습니다.")
        }

        parcel.markAsClaimed(parcel.owner)

        eventPublisher.publishEvent(ParcelClaimedEvent(parcel.id))

        return ParcelClaimResponse.from(parcel)
    }
}
