package com.example.taekbaewatshongserver.domain.chat.dto.request

import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "채팅 신고 처리 요청")
data class ChatReportProcessRequest(
    @field:Schema(description = "바꿀 처리 상태. RECEIVED(접수) / RESOLVED(처리 완료) / REJECTED(기각)", example = "RESOLVED", requiredMode = Schema.RequiredMode.REQUIRED)
    val status: ChatReportStatus,
    @field:Schema(description = "신고된 메시지를 숨길지 여부 (기본 false). status가 RESOLVED일 때만 true로 보낼 수 있고, 한 번 숨긴 메시지는 되돌릴 수 없다.", example = "true")
    val hideMessage: Boolean = false,
)
