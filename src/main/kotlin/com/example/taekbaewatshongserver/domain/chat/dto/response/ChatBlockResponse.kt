package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.chat.entity.ChatBlock
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "차단한 사용자")
data class ChatBlockResponse(
    @field:Schema(description = "차단한 사용자")
    val user: ChatPartnerResponse,
    @field:Schema(description = "차단한 시각", example = "2026-12-08T10:00:00")
    val blockedAt: LocalDateTime,
) {
    companion object {
        fun from(block: ChatBlock): ChatBlockResponse = ChatBlockResponse(
            user = ChatPartnerResponse.from(block.blocked),
            blockedAt = block.createdAt,
        )
    }
}
