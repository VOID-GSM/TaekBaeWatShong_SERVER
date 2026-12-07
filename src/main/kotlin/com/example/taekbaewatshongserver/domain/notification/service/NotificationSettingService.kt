package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationSettingResponse
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.NotificationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional(readOnly = true)
class NotificationSettingService(
    private val notificationSettingRepository: NotificationSettingRepository,
) {

    fun getSetting(user: User): NotificationSettingResponse = NotificationSettingResponse.from(notificationSettingRepository.findByUserId(user.id!!))

    @Transactional
    fun updateSetting(user: User, request: NotificationSettingUpdateRequest): NotificationSettingResponse {
        val pushEnabled = request.pushEnabled ?: throw NotificationException.InvalidSetting()

        notificationSettingRepository.upsert(user.id!!, pushEnabled, LocalDateTime.now())
        return NotificationSettingResponse(pushEnabled = pushEnabled)
    }

    fun isPushEnabled(userId: Long): Boolean = !notificationSettingRepository.existsByUserIdAndPushEnabledFalse(userId)
}
