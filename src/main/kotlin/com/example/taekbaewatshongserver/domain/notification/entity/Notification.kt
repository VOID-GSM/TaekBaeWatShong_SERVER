package com.example.taekbaewatshongserver.domain.notification.entity

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.*
import java.time.LocalDateTime

@Entity
@Table(
    name = "notifications",
    uniqueConstraints = [
        UniqueConstraint(
            name = "uk_notification_parcel_type_unclaimed_days",
            columnNames = ["parcel_id", "type", "unclaimedDays"],
        ),
    ],
)
class Notification(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    val type: NotificationType,

    @Column(nullable = false)
    val title: String,

    @Column(nullable = false, length = 500)
    val message: String,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parcel_id", nullable = false)
    val parcel: Parcel,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipient_id", nullable = false)
    val recipient: User,

    val unclaimedDays: Int? = null,

    @Column(nullable = false)
    var isRead: Boolean = false,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    // 사용자가 지운 시각. 행을 남겨 두어야 방치 재알림·대리 수령인 지정 알림이 같은 택배에 다시 가지 않으므로 숨기기만 한다.
    var deletedAt: LocalDateTime? = null
        protected set

    val isDeleted: Boolean
        get() = deletedAt != null

    fun markAsRead() {
        this.isRead = true
    }

    fun delete(now: LocalDateTime = LocalDateTime.now()) {
        if (deletedAt == null) this.deletedAt = now
    }
}
