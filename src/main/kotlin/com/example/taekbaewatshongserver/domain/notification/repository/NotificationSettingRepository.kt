package com.example.taekbaewatshongserver.domain.notification.repository

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface NotificationSettingRepository : JpaRepository<NotificationSetting, Long> {

    fun findByUserId(userId: Long): NotificationSetting?

    fun existsByUserIdAndPushEnabledFalse(userId: Long): Boolean

    @Modifying(flushAutomatically = true)
    @Query("delete from NotificationSetting s where s.user = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
