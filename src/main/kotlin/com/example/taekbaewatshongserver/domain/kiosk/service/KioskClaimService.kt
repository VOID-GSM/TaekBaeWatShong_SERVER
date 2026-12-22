package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.dto.request.KioskClaimRequest
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimableListResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimerScanResponse
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelClaimedEvent
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 키오스크 수령 흐름: 수령 QR 확인으로 세션을 연 뒤, 그 사람이 가져갈 수 있는 택배를 보여 주고 여러 개를 한 번에 회수한다.
 *
 * 수령 QR은 세션을 열 때 한 번 쓰고 폐기하므로, 택배가 여러 개여도 QR을 다시 발급할 필요가 없다.
 */
@Service
@Transactional(readOnly = true)
class KioskClaimService(
    private val parcelRepository: ParcelRepository,
    private val parcelClaimQrRepository: ParcelClaimQrRepository,
    private val kioskSessionService: KioskSessionService,
    private val eventPublisher: ApplicationEventPublisher,
) {
    @Transactional
    fun scanClaimerQr(kiosk: User, qrToken: String): KioskClaimerScanResponse {
        val token = qrToken.trim()
        val claimQr = parcelClaimQrRepository.findByQrToken(token)
            ?.takeUnless { it.isExpired(LocalDateTime.now()) }
            ?: throw ParcelException.InvalidClaimQr()
        // 찍힌 QR로 다른 키오스크에서 또 세션을 열지 못하게 한 번 쓰면 폐기한다. 동시에 쓰이면 한쪽만 성공한다.
        if (parcelClaimQrRepository.consume(token) == 0) {
            throw ParcelException.InvalidClaimQr()
        }
        val claimer = claimQr.user
        val session = kioskSessionService.openForClaimer(kiosk, claimer)
        val claimableCount = parcelRepository.countByStatusAndClaimableBy(ParcelStatus.ARRIVED, claimer)
        return KioskClaimerScanResponse.of(session, claimer, claimableCount)
    }

    @Transactional
    fun getClaimable(kiosk: User, sessionToken: String?): KioskClaimableListResponse {
        val claimer = resolveClaimer(kiosk, sessionToken)
        val parcels = parcelRepository.findAllByStatusAndClaimableBy(ParcelStatus.ARRIVED, claimer)
        return KioskClaimableListResponse.of(parcels, claimer)
    }

    @Transactional
    fun claim(kiosk: User, sessionToken: String?, request: KioskClaimRequest): KioskClaimResponse {
        // 실패 목록은 택배 ID로 결과를 돌려주므로 null 원소는 건너뛰지 않고 요청 전체를 거절한다.
        val parcelIds = request.parcelIds.map { it ?: throw KioskException.InvalidParcelIds() }
        val claimer = resolveClaimer(kiosk, sessionToken)
        val claimed = mutableListOf<KioskClaimResponse.Claimed>()
        val failed = mutableListOf<KioskClaimResponse.Failed>()

        // 동시에 같은 택배를 회수하는 요청끼리 교차 대기하지 않도록 id 순서로 한 건씩 잠근다.
        parcelIds.distinct().sorted().forEach { parcelId ->
            val parcel = parcelRepository.findByIdForUpdate(parcelId)
            val reason = when {
                parcel == null -> KioskClaimResponse.Reason.NOT_FOUND
                !parcel.canBeClaimedBy(claimer) -> KioskClaimResponse.Reason.NOT_ALLOWED
                parcel.status != ParcelStatus.ARRIVED -> KioskClaimResponse.Reason.INVALID_STATUS
                else -> null
            }
            if (parcel == null || reason != null) {
                failed += KioskClaimResponse.Failed(parcelId = parcelId, reason = reason ?: KioskClaimResponse.Reason.NOT_FOUND)
                return@forEach
            }
            parcel.markAsClaimed(claimer)
            eventPublisher.publishEvent(ParcelClaimedEvent(parcel.id))
            claimed += KioskClaimResponse.Claimed(parcelId = parcel.id, claimedAt = requireNotNull(parcel.claimedAt))
        }

        return KioskClaimResponse(claimed = claimed, failed = failed)
    }

    // 세션을 연 뒤 탈퇴한 사람의 세션은 없는 세션으로 본다.
    private fun resolveClaimer(kiosk: User, sessionToken: String?): User {
        val claimer = requireNotNull(kioskSessionService.resolve(kiosk, sessionToken, KioskSessionType.CLAIMER).claimer)
        if (claimer.isWithdrawn) {
            throw KioskException.InvalidSession()
        }
        return claimer
    }
}
