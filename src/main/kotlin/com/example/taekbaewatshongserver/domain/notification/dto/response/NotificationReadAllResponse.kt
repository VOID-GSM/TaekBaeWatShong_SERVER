package com.example.taekbaewatshongserver.domain.notification.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "알림 모두 읽음 처리 결과")
data class NotificationReadAllResponse(
    @field:Schema(description = "이번 요청으로 읽음 처리된 알림 개수 (없으면 0)", example = "12")
    val updatedCount: Int,
    @field:Schema(description = "처리 후 남은 안 읽은 알림 개수", example = "0")
    val unreadCount: Int,
)
