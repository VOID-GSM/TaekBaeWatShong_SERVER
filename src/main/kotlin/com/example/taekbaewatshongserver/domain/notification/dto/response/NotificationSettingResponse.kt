package com.example.taekbaewatshongserver.domain.notification.dto.response

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "알림 수신 설정")
data class NotificationSettingResponse(
    @field:Schema(description = "푸시 알림 수신 여부. 설정한 적이 없으면 true다.", example = "true")
    val pushEnabled: Boolean,
) {
    companion object {
        fun from(setting: NotificationSetting?): NotificationSettingResponse = NotificationSettingResponse(
            pushEnabled = setting?.pushEnabled ?: NotificationSetting.DEFAULT_PUSH_ENABLED,
        )
    }
}
