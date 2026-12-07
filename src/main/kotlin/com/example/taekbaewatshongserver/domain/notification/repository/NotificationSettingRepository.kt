package com.example.taekbaewatshongserver.domain.notification.repository

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface NotificationSettingRepository : JpaRepository<NotificationSetting, Long> {

    fun findByUserId(userId: Long): NotificationSetting?

    fun existsByUserIdAndPushEnabledFalse(userId: Long): Boolean

    // 첫 저장이 동시에 와도 유니크 제약 충돌 없이 한 행으로 합친다.
    @Modifying
    @Query(
        value = """
            insert into notification_settings (user_id, push_enabled, updated_at)
            values (:userId, :pushEnabled, :updatedAt)
            on duplicate key update push_enabled = :pushEnabled, updated_at = :updatedAt
        """,
        nativeQuery = true,
    )
    fun upsert(
        @Param("userId") userId: Long,
        @Param("pushEnabled") pushEnabled: Boolean,
        @Param("updatedAt") updatedAt: LocalDateTime,
    ): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from NotificationSetting s where s.user = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
