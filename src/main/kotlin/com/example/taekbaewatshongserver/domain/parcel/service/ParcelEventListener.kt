package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
class ParcelEventListener(
    private val parcelRepository: ParcelRepository,
    private val notificationService: NotificationService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleParcelRegisteredEvent(event: ParcelRegisteredEvent) {
        val parcel = findParcelOrNull(event.parcelId) ?: return
        val owner = parcel.owner

        notificationService.create(
            recipient = owner,
            parcel = parcel,
            type = NotificationType.REGISTERED,
            title = "택배가 등록되었습니다",
            message = "[${parcel.alias}] 택배 등록이 완료되었습니다. 운송장번호: ${parcel.invoiceNumber}",
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 택배 등록이 완료되었습니다.", owner.name, parcel.alias)
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleParcelArrivedEvent(event: ParcelArrivedEvent) {
        val parcel = findParcelOrNull(event.parcelId) ?: return
        val owner = parcel.owner

        notificationService.create(
            recipient = owner,
            parcel = parcel,
            type = NotificationType.ARRIVED,
            title = "택배가 도착했습니다",
            message = "[${parcel.alias}] 택배가 도착했습니다. (${parcel.zone?.description ?: "구역 미배정"})",
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 택배가 {} 구역에 도착했습니다.", owner.name, parcel.alias, parcel.zone?.name ?: "미배정")
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleParcelZoneAssignedEvent(event: ParcelZoneAssignedEvent) {
        val parcel = findParcelOrNull(event.parcelId) ?: return
        val owner = parcel.owner

        notificationService.create(
            recipient = owner,
            parcel = parcel,
            type = NotificationType.ZONE_ASSIGNED,
            title = "보관 구역이 배정되었습니다",
            message = "[${parcel.alias}] 택배가 ${parcel.zone?.description ?: "미배정"} 에 배정되었습니다.",
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 택배가 {} 구역에 배정되었습니다.", owner.name, parcel.alias, parcel.zone?.name)
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleParcelClaimedEvent(event: ParcelClaimedEvent) {
        val parcel = findParcelOrNull(event.parcelId) ?: return
        val owner = parcel.owner
        val proxy = parcel.claimedBy?.takeIf { it.id != owner.id }

        notificationService.create(
            recipient = owner,
            parcel = parcel,
            type = NotificationType.CLAIMED,
            title = if (proxy == null) "택배를 수령했습니다" else "다른 사람이 택배를 수령했습니다",
            message = if (proxy == null) {
                "[${parcel.alias}] 택배 수령이 완료되었습니다."
            } else {
                "[${parcel.alias}] ${proxy.name}님이 택배를 대신 수령했습니다."
            },
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 택배 수령이 완료되었습니다.", owner.name, parcel.alias)
    }

    // 지정과 해제를 빠르게 반복해도 알림이 하나만 생기도록, 택배를 잠근 채 이미 보냈는지 확인하고 만든다.
    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleParcelDelegatedEvent(event: ParcelDelegatedEvent) {
        val parcel = parcelRepository.findByIdForUpdate(event.parcelId) ?: return
        // 알림을 만들기 전에 주인이 다른 사람으로 바꾸거나 해제했으면 보내지 않는다.
        val delegate = parcel.delegate?.takeIf { it.id == event.delegateId } ?: return
        if (notificationService.exists(delegate, parcel, NotificationType.DELEGATED)) return

        notificationService.create(
            recipient = delegate,
            parcel = parcel,
            type = NotificationType.DELEGATED,
            title = "택배 대리 수령을 부탁받았습니다",
            message = "${parcel.owner.name}님이 [${parcel.alias}] 택배의 대리 수령인으로 지정했습니다.",
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 대리 수령인으로 지정되었습니다.", delegate.name, parcel.alias)
    }

    private fun findParcelOrNull(parcelId: Long): Parcel? {
        val parcel = parcelRepository.findById(parcelId).orElse(null)
        if (parcel == null) {
            log.warn("[알림 발생 실패] 택배를 찾을 수 없습니다. parcelId: {}", parcelId)
        }
        return parcel
    }
}
