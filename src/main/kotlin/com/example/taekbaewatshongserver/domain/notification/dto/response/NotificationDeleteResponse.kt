package com.example.taekbaewatshongserver.domain.notification.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "알림 삭제 결과")
data class NotificationDeleteResponse(
    @field:Schema(description = "이번 요청으로 지운 알림 개수 (없으면 0)", example = "30")
    val deletedCount: Int,
    @field:Schema(description = "삭제 후 남은 안 읽은 알림 개수", example = "0")
    val unreadCount: Int,
)
