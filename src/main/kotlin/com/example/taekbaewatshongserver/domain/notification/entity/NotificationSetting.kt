package com.example.taekbaewatshongserver.domain.notification.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import java.time.LocalDateTime

// users 테이블에 NOT NULL 컬럼을 더하면 ddl-auto: update가 기존 행을 false로 채워 모두의 푸시가 꺼진다.
// 그래서 별도 테이블에 두고, 행이 없는 사용자는 기본값(켜짐)으로 본다.
@Entity
@Table(name = "notification_settings")
class NotificationSetting(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    val user: User,

    @Column(nullable = false)
    var pushEnabled: Boolean = DEFAULT_PUSH_ENABLED,

    @Column(nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now(),
) {
    fun changePushEnabled(enabled: Boolean) {
        this.pushEnabled = enabled
        this.updatedAt = LocalDateTime.now()
    }

    companion object {
        const val DEFAULT_PUSH_ENABLED = true
    }
}
