package com.example.taekbaewatshongserver.domain.notification.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

@Schema(description = "알림 여러 건 삭제 요청")
data class NotificationDeleteRequest(
    @field:Size(min = 1, max = MAX_SIZE, message = "지울 알림은 1개 이상 ${MAX_SIZE}개 이하로 선택해 주세요.")
    @field:Schema(description = "지울 알림 ID. 빼면(또는 본문 없이 보내면) 받은 알림을 모두 지운다. 본인 알림이 아니거나 이미 지운 ID는 건너뛴다.", example = "[1, 2, 3]")
    val notificationIds: List<Long>? = null,
) {
    companion object {
        const val MAX_SIZE = 100
    }
}
