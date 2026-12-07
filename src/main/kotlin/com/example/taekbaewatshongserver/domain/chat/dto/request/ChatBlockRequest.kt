package com.example.taekbaewatshongserver.domain.chat.dto.request

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "사용자 차단 요청")
data class ChatBlockRequest(
    @field:Schema(description = "차단할 사용자 ID", example = "3", requiredMode = Schema.RequiredMode.REQUIRED)
    val userId: Long,
)
