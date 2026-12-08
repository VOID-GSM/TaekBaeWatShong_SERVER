package com.example.taekbaewatshongserver.domain.chat.dto.response

import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "채팅 신고 목록 (관리자용)")
data class ChatReportListResponse(
    @field:Schema(description = "신고 목록 (최근에 접수된 순)")
    val reports: List<ChatReportResponse>,
)
