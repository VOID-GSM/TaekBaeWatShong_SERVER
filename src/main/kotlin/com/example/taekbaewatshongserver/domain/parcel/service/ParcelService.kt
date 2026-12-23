package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.parcel.dto.request.*
import com.example.taekbaewatshongserver.domain.parcel.dto.response.*
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime

@Service
@Transactional(readOnly = true)
class ParcelService(
    private val parcelRepository: ParcelRepository,
    private val parcelClaimQrRepository: ParcelClaimQrRepository,
    private val trackingService: SmartTaekbaeTrackingService,
    private val eventPublisher: ApplicationEventPublisher,
    transactionManager: PlatformTransactionManager,
) {
    // 일괄 도착 처리에서 운송장마다 따로 커밋하려고 쓴다.
    private val separateTransaction = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    // 택배 등록에서 외부 배송 조회 앞뒤의 DB 작업만 짧은 트랜잭션으로 묶으려고 쓴다.
    private val readTransaction = TransactionTemplate(transactionManager).apply { isReadOnly = true }
    private val writeTransaction = TransactionTemplate(transactionManager)

    /**
     * 외부 배송 조회는 느리면 수 초가 걸리므로 트랜잭션 밖에서 하고, 중복 확인은 [readTransaction], 저장과 이벤트 발행은 [writeTransaction]으로 따로 묶는다.
     * 트랜잭션 없이 쿼리를 실행하면 그 EntityManager가 메서드가 끝날 때까지 남아 커넥션을 쥐므로, 중복 확인도 트랜잭션 안에서 끝낸다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun registerParcel(user: User, request: ParcelRegisterRequest): ParcelResponse {
        val invoiceNumber = InvoiceNumber.from(request.invoiceNumber)

        if (readTransaction.execute { parcelRepository.existsByInvoiceNumber(invoiceNumber) } == true) {
            throw ParcelException.Conflict("이미 등록된 운송장 번호입니다.")
        }

        val tracking = trackingService.track(request.deliveryCompany, invoiceNumber.value)
        if (tracking is TrackingResult.InvalidInvoice) {
            throw ParcelException.InvalidInvoice("유효하지 않은 운송장 번호이거나 조회할 수 없는 택배입니다.")
        }
        val alias = request.alias?.takeIf { it.isNotBlank() } ?: user.name

        val parcel = Parcel(
            deliveryCompany = request.deliveryCompany,
            invoiceNumber = invoiceNumber,
            alias = alias,
            owner = user,
        )
        // 학교에 도착한 뒤 늦게 등록한 택배는 자동 배송 조회와 같은 상태(배송 완료 후 스캔 대기)로 둔다.
        val arrivedByCarrier = (tracking as? TrackingResult.Found)?.stage
            ?.let { parcel.updateDeliveryStage(it) }
            ?: false

        // 이벤트 리스너는 커밋 뒤에만 실행되므로 발행도 저장과 같은 트랜잭션 안에서 한다.
        return try {
            writeTransaction.execute {
                val savedParcel = parcelRepository.save(parcel)
                eventPublisher.publishEvent(ParcelRegisteredEvent(savedParcel.id))
                if (arrivedByCarrier) eventPublisher.publishEvent(ParcelArrivedEvent(savedParcel.id))
                ParcelResponse.from(savedParcel, LocalDateTime.now())
            }!!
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
            null -> parcelRepository.findAllExcludingClaimedBefore(
                claimed = ParcelStatus.CLAIMED,
                claimedAfter = threeDaysAgo,
            )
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
            ParcelStatus.PENDING, ParcelStatus.ARRIVED -> parcelRepository.findAllByOwnerAndStatusOrderByCreatedAtDesc(user, status)
            null -> parcelRepository.findAllByOwnerExcludingClaimedBefore(
                owner = user,
                claimed = ParcelStatus.CLAIMED,
                claimedAfter = threeDaysAgo,
            )
        }

        return ParcelListResponse(parcels.map { ParcelResponse.from(it, now) })
    }

    @Transactional
    fun completeParcelScan(request: ParcelCompleteRequest): ParcelResponse {
        val invoiceNumber = InvoiceNumber.from(request.invoiceNumber)
        val parcel = parcelRepository.findByInvoiceNumberForUpdate(invoiceNumber)
            ?: throw ParcelException.NotFound("해당 운송장 번호의 택배를 찾을 수 없습니다. (${invoiceNumber.raw.trim()})")

        arriveByScan(parcel, request.zone)

        return ParcelResponse.from(parcel, LocalDateTime.now())
    }

    /**
     * 여러 택배를 한 번에 도착 처리한다. 택배마다 [completeParcelScan]과 같은 규칙(도착 알림, 자동 도착 택배의 첫 스캔)을 적용한다.
     * 처리할 수 없는 택배는 건너뛰고 실패 목록에 담으며, 나머지는 그대로 처리한다.
     *
     * 운송장마다 따로 커밋하므로 하나가 잠금 대기 시간 초과 등으로 실패해도 앞서 처리한 택배는 되돌리지 않는다.
     * 한 트랜잭션이 잠그는 택배는 하나뿐이라 다른 요청과 교착되지 않고, 키오스크 스캔도 일괄 처리 전체를 기다리지 않는다.
     *
     * [driver]는 키오스크 기사 세션으로 처리할 때 택배를 가져온 기사이며, 도착 처리된 택배에 함께 기록한다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun completeParcelScans(request: ParcelBulkCompleteRequest, driver: Driver? = null): ParcelBulkCompleteResponse {
        val arrived = mutableListOf<ParcelBulkCompleteResponse.ArrivedParcel>()
        val failed = mutableListOf<ParcelBulkCompleteResponse.FailedInvoice>()

        // 결과를 운송장 번호 순으로 돌려주고 같은 운송장을 한 번만 처리하도록 정규화한 값으로 모은다.
        val invoiceNumbers = sortedSetOf<InvoiceNumber>(compareBy { it.value })
        request.invoiceNumbers.forEach { raw: String? ->
            try {
                invoiceNumbers += InvoiceNumber.from(raw.orEmpty())
            } catch (e: ParcelException.InvalidInvoice) {
                failed += ParcelBulkCompleteResponse.FailedInvoice(raw.orEmpty(), ParcelBulkCompleteResponse.Reason.INVALID_INVOICE, e.message.orEmpty())
            }
        }

        invoiceNumbers.forEach { invoiceNumber ->
            val normalized = invoiceNumber.value
            val result = try {
                separateTransaction.execute {
                    parcelRepository.findByInvoiceNumberForUpdate(invoiceNumber)?.let { parcel ->
                        arriveByScan(parcel, request.zone, driver)
                        ParcelBulkCompleteResponse.ArrivedParcel.from(parcel)
                    }
                }
            } catch (e: ParcelException.InvalidStatus) {
                failed += ParcelBulkCompleteResponse.FailedInvoice(normalized, ParcelBulkCompleteResponse.Reason.INVALID_STATUS, e.message.orEmpty())
                return@forEach
            } catch (e: PessimisticLockingFailureException) {
                failed += ParcelBulkCompleteResponse.FailedInvoice(
                    normalized,
                    ParcelBulkCompleteResponse.Reason.LOCK_CONFLICT,
                    "다른 요청이 이 택배를 처리하고 있어 도착 처리하지 못했습니다. 다시 시도해 주세요.",
                )
                return@forEach
            }

            if (result == null) {
                failed += ParcelBulkCompleteResponse.FailedInvoice(
                    normalized,
                    ParcelBulkCompleteResponse.Reason.NOT_FOUND,
                    "해당 운송장 번호의 택배를 찾을 수 없습니다. ($normalized)",
                )
            } else {
                arrived += result
            }
        }

        return ParcelBulkCompleteResponse(arrived = arrived, failed = failed)
    }

    private fun arriveByScan(parcel: Parcel, zone: Zone?, driver: Driver? = null) {
        if (parcel.isAwaitingScan) {
            // 도착 알림은 배송 완료가 조회됐을 때 이미 보냈으므로 구역이 바뀐 것만 알린다.
            val zoneChanged = zone != null && zone != parcel.zone
            parcel.confirmArrivalByScan(zone, driver)
            if (zoneChanged) eventPublisher.publishEvent(ParcelZoneAssignedEvent(parcel.id))
        } else {
            parcel.markAsArrived(zone, driver)
            eventPublisher.publishEvent(ParcelArrivedEvent(parcel.id))
        }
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
                        unclaimedDays = parcel.unclaimedDays(now),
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
        val threshold = Parcel.overdueArrivedAtThreshold(now)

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
        // 삭제와 겹치면 이미 지워진 행을 갱신하다 실패하므로, 삭제와 같은 행 잠금을 잡는다.
        val parcel = parcelRepository.findByIdForUpdate(parcelId)
            ?: throw ParcelException.NotFound("존재하지 않는 택배 ID입니다.")

        // 같은 구역으로 다시 저장한 경우에는 알림을 다시 보내지 않는다.
        val zoneChanged = request.zone != parcel.zone
        parcel.updateZone(request.zone)

        if (zoneChanged && parcel.status == ParcelStatus.ARRIVED) {
            eventPublisher.publishEvent(ParcelZoneAssignedEvent(parcel.id))
        }

        return ParcelZoneAssignResponse.from(parcel)
    }

    @Transactional
    fun claimParcel(user: User, request: ParcelClaimRequest): ParcelClaimResponse {
        // 키오스크 수령과 겹쳐 가져간 사람 기록을 덮어쓰지 않도록 잠근다.
        val parcel = parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from(request.invoiceNumber))
            ?: throw ParcelException.NotFound("해당 운송장 번호의 택배를 찾을 수 없습니다.")

        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인의 택배만 회수 처리할 수 있습니다.")
        }

        parcel.markAsClaimed(parcel.owner)

        eventPublisher.publishEvent(ParcelClaimedEvent(parcel.id))

        return ParcelClaimResponse.from(parcel)
    }

    /**
     * 키오스크는 택배 상태를 모르므로, 상태를 보고 도착·수령 중 할 처리를 서버가 고른다.
     *
     * 수령은 가져갈 사람의 QR이 있어야 한다. 없으면 바꾸지 않고 QR을 요청하므로, 도착 스캔이 두 번 전송돼도 수령으로 넘어가지 않는다.
     * 주인과 주인이 지정한 대리 수령인의 QR만 받고, 누가 가져갔는지 기록한다.
     */
    @Transactional
    fun scanAtKiosk(request: ParcelKioskScanRequest): ParcelKioskScanResponse {
        val invoiceNumber = InvoiceNumber.from(request.invoiceNumber)
        val parcel = parcelRepository.findByInvoiceNumberForUpdate(invoiceNumber)
            ?: throw ParcelException.NotFound("해당 운송장 번호의 택배를 찾을 수 없습니다. (${invoiceNumber.raw.trim()})")
        val claimerQrToken = request.claimerQrToken?.trim()?.ifEmpty { null }

        val action = when (parcel.status) {
            ParcelStatus.PENDING -> {
                if (claimerQrToken != null) {
                    throw ParcelException.InvalidStatus("아직 도착 처리되지 않은 택배입니다. 도착 처리한 뒤 수령해 주세요.")
                }
                arriveByScan(parcel, request.zone)
                ParcelKioskScanResponse.Action.ARRIVED
            }
            ParcelStatus.ARRIVED -> if (claimerQrToken == null && parcel.isAwaitingScan) {
                // 택배사 배송 완료로 먼저 도착 처리된 택배는 이번이 실물의 첫 스캔이므로 도착과 구역을 기록한다.
                arriveByScan(parcel, request.zone)
                ParcelKioskScanResponse.Action.ARRIVED
            } else if (claimerQrToken == null) {
                ParcelKioskScanResponse.Action.CLAIMER_REQUIRED
            } else {
                val claimQr = parcelClaimQrRepository.findByQrToken(claimerQrToken)
                    ?.takeUnless { it.isExpired(LocalDateTime.now()) }
                    ?: throw ParcelException.InvalidClaimQr()
                if (!parcel.canBeClaimedBy(claimQr.user)) {
                    throw ParcelException.ClaimerNotAllowed()
                }
                // 찍힌 QR로 다른 사람이 또 가져가지 못하게 한 번 쓰면 폐기한다.
                if (parcelClaimQrRepository.consume(claimerQrToken) == 0) {
                    throw ParcelException.InvalidClaimQr()
                }
                parcel.markAsClaimed(claimQr.user)
                eventPublisher.publishEvent(ParcelClaimedEvent(parcel.id))
                ParcelKioskScanResponse.Action.CLAIMED
            }
            ParcelStatus.CLAIMED -> throw ParcelException.InvalidStatus("이미 수령 완료된 택배입니다.")
        }

        return ParcelKioskScanResponse.from(action, parcel, LocalDateTime.now())
    }
}
