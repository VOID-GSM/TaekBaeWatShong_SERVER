package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessageReport
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportReason
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "접수된 채팅 신고")
data class ChatMessageReportResponse(
    @field:Schema(description = "신고 ID", example = "1")
    val id: Long,
    @field:Schema(description = "신고한 메시지 ID", example = "250")
    val messageId: Long,
    @field:Schema(description = "신고 사유", example = "ABUSE")
    val reason: ChatReportReason,
    @field:Schema(description = "처리 상태", example = "RECEIVED")
    val status: ChatReportStatus,
    @field:Schema(description = "신고한 시각", example = "2026-12-08T10:00:00")
    val createdAt: LocalDateTime,
) {
    companion object {
        fun from(report: ChatMessageReport): ChatMessageReportResponse = ChatMessageReportResponse(
            id = report.id,
            messageId = report.message.id,
            reason = report.reason,
            status = report.status,
            createdAt = report.createdAt,
        )
    }
}
