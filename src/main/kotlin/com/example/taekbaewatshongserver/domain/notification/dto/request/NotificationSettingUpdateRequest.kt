package com.example.taekbaewatshongserver.domain.notification.dto.request

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "알림 수신 설정 변경 요청")
data class NotificationSettingUpdateRequest(
    // Boolean으로 받으면 값이 빠졌을 때 Jackson이 false로 채워 푸시가 조용히 꺼지므로, null로 받아 400으로 거절한다.
    @field:Schema(description = "푸시 알림 수신 여부", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
    val pushEnabled: Boolean? = null,
)
