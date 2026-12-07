package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationSettingResponse
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.NotificationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class NotificationSettingService(
    private val notificationSettingRepository: NotificationSettingRepository,
) {

    fun getSetting(user: User): NotificationSettingResponse = NotificationSettingResponse.from(notificationSettingRepository.findByUserId(user.id!!))

    @Transactional
    fun updateSetting(user: User, request: NotificationSettingUpdateRequest): NotificationSettingResponse {
        val pushEnabled = request.pushEnabled ?: throw NotificationException.InvalidSetting()

        val existing = notificationSettingRepository.findByUserId(user.id!!)
        if (existing != null) {
            existing.changePushEnabled(pushEnabled)
            return NotificationSettingResponse.from(existing)
        }

        return try {
            NotificationSettingResponse.from(
                notificationSettingRepository.saveAndFlush(NotificationSetting(user = user, pushEnabled = pushEnabled)),
            )
        } catch (e: DataIntegrityViolationException) {
            throw NotificationException.Conflict("알림 설정을 저장하는 중입니다. 다시 시도해주세요.")
        }
    }

    fun isPushEnabled(userId: Long): Boolean = !notificationSettingRepository.existsByUserIdAndPushEnabledFalse(userId)
}
