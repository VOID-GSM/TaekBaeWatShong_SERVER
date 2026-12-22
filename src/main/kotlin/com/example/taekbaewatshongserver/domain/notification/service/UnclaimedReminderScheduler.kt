package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.LocalDateTime

@Component
class UnclaimedReminderScheduler(
    private val parcelRepository: ParcelRepository,
    private val notificationRepository: NotificationRepository,
    private val notificationService: NotificationService,
    @Value("\${notification.unclaimed-reminder.days:1,3,5}") reminderDaysProperty: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val reminderDays = reminderDaysProperty
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { it.toIntOrNull() }
        .ifEmpty { DEFAULT_REMINDER_DAYS }
        .sortedDescending()

    companion object {
        private val DEFAULT_REMINDER_DAYS = listOf(1, 3, 5)
    }

    /**
     * 미수령 일수([Parcel.unclaimedDays], 도착 후 24시간 단위)가 재알림 단계에 이른 택배에 그 단계 알림을 한 번씩 보낸다.
     * 실행 간격이 24시간 이하면 실행 사이에 미수령 일수가 1보다 많이 늘지 않아 모든 단계를 지나고, 단계는 (택배, 단계) 유니크 키로 한 번만 보낸다.
     * 단계에 이른 뒤 첫 실행 때 보내므로 알림은 단계에 이른 시각보다 최대 실행 간격만큼 늦을 수 있다.
     * 기본값은 08~20시 매시 정각이라 낮에는 1시간 이내로 늦고, 20시 이후에 단계에 이르면 다음 날 08시에 보낸다(가장 긴 간격 12시간).
     */
    @Scheduled(cron = "\${notification.unclaimed-reminder.cron:0 0 8-20 * * *}", zone = ServerTimeZone.ID)
    fun sendUnclaimedReminders() {
        sendUnclaimedReminders(LocalDateTime.now())
    }

    fun sendUnclaimedReminders(now: LocalDateTime) {
        val arrivedParcels = parcelRepository.findAllByStatusOrderByCreatedAtDesc(ParcelStatus.ARRIVED)

        for (parcel in arrivedParcels) {
            val elapsedDays = parcel.unclaimedDays(now)

            val targetDay = reminderDays.firstOrNull { it <= elapsedDays } ?: continue

            val alreadySent = notificationRepository.existsByParcelAndTypeAndUnclaimedDays(
                parcel = parcel,
                type = NotificationType.UNCLAIMED_REMINDER,
                unclaimedDays = targetDay,
            )
            if (alreadySent) continue

            try {
                notificationService.create(
                    recipient = parcel.owner,
                    parcel = parcel,
                    type = NotificationType.UNCLAIMED_REMINDER,
                    title = "택배 수령이 지연되고 있습니다",
                    message = "[${parcel.alias}] 택배가 도착 후 ${elapsedDays}일째 보관 중입니다. 수령해주세요.",
                    unclaimedDays = targetDay,
                )
                log.info("[알림 발생] 수신자: {} | 내용: [{}] 택배가 도착 후 {}일째 미수령 상태입니다.", parcel.owner.name, parcel.alias, elapsedDays)
            } catch (e: DataIntegrityViolationException) {
                log.info("[알림 발생 스킵] 이미 다른 프로세스에서 발송된 리마인더입니다. parcelId: {}, unclaimedDays: {}", parcel.id, targetDay)
            } catch (e: Exception) {
                log.error("[알림 발생 실패] parcelId: {}, unclaimedDays: {}", parcel.id, targetDay, e)
            }
        }
    }
}
