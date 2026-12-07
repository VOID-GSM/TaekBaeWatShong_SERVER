package com.example.taekbaewatshongserver.domain.notification.repository

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import org.springframework.data.jpa.repository.JpaRepository

interface NotificationSettingRepository : JpaRepository<NotificationSetting, Long> {

    fun findByUserId(userId: Long): NotificationSetting?

    fun existsByUserIdAndPushEnabledFalse(userId: Long): Boolean
}
