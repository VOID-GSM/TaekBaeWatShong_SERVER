package com.example.taekbaewatshongserver.domain.chat.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "내 차단 목록")
data class ChatBlockListResponse(
    @field:Schema(description = "차단한 사용자 목록 (최근에 차단한 순)")
    val blocks: List<ChatBlockResponse>,
)
