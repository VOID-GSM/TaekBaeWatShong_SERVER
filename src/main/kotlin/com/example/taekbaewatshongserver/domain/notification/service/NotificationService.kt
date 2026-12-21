package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationDeleteResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationListResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationReadAllResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationReadResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationResponse
import com.example.taekbaewatshongserver.domain.notification.entity.Notification
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.NotificationException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.PageRequest
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

private const val DEFAULT_SIZE = 20
private const val MAX_SIZE = 100

@Service
@Transactional(readOnly = true)
class NotificationService(
    private val notificationRepository: NotificationRepository,
    private val eventPublisher: ApplicationEventPublisher,
) {

    fun getNotifications(user: User, cursor: Long?, size: Int?): NotificationListResponse {
        val pageSize = (size ?: DEFAULT_SIZE).coerceIn(1, MAX_SIZE)
        val pageable = PageRequest.of(0, pageSize + 1)

        val notifications = if (cursor != null) {
            notificationRepository.findByRecipientAndIdLessThanAndDeletedAtIsNullOrderByIdDesc(user, cursor, pageable)
        } else {
            notificationRepository.findByRecipientAndDeletedAtIsNullOrderByIdDesc(user, pageable)
        }

        val hasNext = notifications.size > pageSize
        val content = if (hasNext) notifications.subList(0, pageSize) else notifications
        val nextCursor = if (hasNext) content.last().id else null

        val unreadCount = unreadCountOf(user)

        return NotificationListResponse(
            unreadCount = unreadCount,
            notifications = content.map { NotificationResponse.from(it) },
            nextCursor = nextCursor,
        )
    }

    @Transactional
    fun markAsRead(user: User, notificationId: Long): NotificationReadResponse {
        val notification = loadOwn(user, notificationId, "본인의 알림만 읽음 처리할 수 있습니다.")

        notification.markAsRead()

        val unreadCount = unreadCountOf(user)

        return NotificationReadResponse(
            id = notification.id,
            isRead = notification.isRead,
            unreadCount = unreadCount,
        )
    }

    @Transactional
    fun markAllAsRead(user: User): NotificationReadAllResponse {
        val updatedCount = notificationRepository.markAllAsReadOf(user)
        return NotificationReadAllResponse(updatedCount = updatedCount, unreadCount = unreadCountOf(user))
    }

    @Transactional
    fun delete(user: User, notificationId: Long) {
        val notification = loadOwn(user, notificationId, "본인의 알림만 삭제할 수 있습니다.")
        notification.delete()
    }

    /** [notificationIds]가 없으면 받은 알림을 모두 지운다. 본인 알림이 아니거나 이미 지운 ID는 건너뛴다. */
    @Transactional
    fun deleteAll(user: User, notificationIds: List<Long>?): NotificationDeleteResponse {
        val now = LocalDateTime.now()
        val deletedCount = if (notificationIds == null) {
            notificationRepository.softDeleteAllOf(user, now)
        } else {
            notificationRepository.softDeleteAllOfByIds(user, notificationIds.toSet(), now)
        }
        return NotificationDeleteResponse(deletedCount = deletedCount, unreadCount = unreadCountOf(user))
    }

    // 지운 알림은 없는 알림과 같게 404로 본다. 지운 알림의 푸시를 눌러 읽음 처리해도 404다.
    private fun loadOwn(user: User, notificationId: Long, deniedMessage: String): Notification {
        val notification = notificationRepository.findById(notificationId)
            .orElseThrow { NotificationException.NotFound() }
        if (notification.isDeleted) {
            throw NotificationException.NotFound()
        }
        if (notification.recipient.id != user.id) {
            throw AccessDeniedException(deniedMessage)
        }
        return notification
    }

    private fun unreadCountOf(user: User): Int = notificationRepository.countByRecipientAndIsReadFalseAndDeletedAtIsNull(user).toInt()

    fun exists(recipient: User, parcel: Parcel, type: NotificationType): Boolean = notificationRepository.existsByParcelAndRecipientAndType(parcel, recipient, type)

    @Transactional
    fun create(
        recipient: User,
        parcel: Parcel,
        type: NotificationType,
        title: String,
        message: String,
        unclaimedDays: Int? = null,
        reportId: Long? = null,
    ): Notification {
        val notification = Notification(
            type = type,
            title = title,
            message = message,
            parcel = parcel,
            recipient = recipient,
            unclaimedDays = unclaimedDays,
        )
        val saved = notificationRepository.save(notification)

        val recipientId = recipient.id
        if (recipientId != null) {
            eventPublisher.publishEvent(
                NotificationCreatedEvent(
                    notificationId = saved.id,
                    recipientId = recipientId,
                    parcelId = parcel.id,
                    type = type,
                    title = title,
                    message = message,
                    reportId = reportId,
                ),
            )
        }
        return saved
    }
}
