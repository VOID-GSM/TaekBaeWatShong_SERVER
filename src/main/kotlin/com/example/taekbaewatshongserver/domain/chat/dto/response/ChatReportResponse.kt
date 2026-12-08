package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessageReport
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportReason
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "채팅 신고 (관리자용)")
data class ChatReportResponse(
    @field:Schema(description = "신고 ID", example = "1")
    val id: Long,
    @field:Schema(description = "신고 사유", example = "ABUSE")
    val reason: ChatReportReason,
    @field:Schema(description = "신고 사유 표시 문구", example = "욕설·비하·괴롭힘")
    val reasonDescription: String,
    @field:Schema(description = "신고자가 적은 추가 설명 (없으면 null)", example = "계속 욕설을 보냅니다.")
    val detail: String? = null,
    @field:Schema(description = "처리 상태", example = "RECEIVED")
    val status: ChatReportStatus,
    @field:Schema(description = "신고한 사용자")
    val reporter: ChatPartnerResponse,
    @field:Schema(description = "신고된 메시지")
    val message: ReportedMessage,
    @field:Schema(description = "마지막으로 처리한 관리자 이름 (처리 전이면 null)", example = "김택배")
    val processedByName: String? = null,
    @field:Schema(description = "마지막 처리 시각 (처리 전이면 null)", example = "2026-12-08T11:00:00")
    val processedAt: LocalDateTime? = null,
    @field:Schema(description = "신고한 시각", example = "2026-12-08T10:00:00")
    val createdAt: LocalDateTime,
) {
    @Schema(description = "신고된 메시지. 관리자는 숨긴 뒤에도 원래 내용을 본다.")
    data class ReportedMessage(
        @field:Schema(description = "메시지 ID", example = "250")
        val id: Long,
        @field:Schema(description = "채팅방 ID", example = "1")
        val roomId: Long,
        @field:Schema(description = "보낸 사람")
        val sender: ChatPartnerResponse,
        @field:Schema(description = "원래 메시지 내용", example = "부적절한 메시지")
        val content: String,
        @field:Schema(description = "숨김 처리 여부", example = "false")
        val hidden: Boolean,
        @field:Schema(description = "보낸 시각", example = "2026-12-08T09:59:00")
        val createdAt: LocalDateTime,
    ) {
        companion object {
            fun from(message: ChatMessage): ReportedMessage = ReportedMessage(
                id = message.id,
                roomId = message.room.id,
                sender = ChatPartnerResponse.from(message.sender),
                content = message.content,
                hidden = message.isHidden,
                createdAt = message.createdAt,
            )
        }
    }

    companion object {
        fun from(report: ChatMessageReport): ChatReportResponse = ChatReportResponse(
            id = report.id,
            reason = report.reason,
            reasonDescription = report.reason.description,
            detail = report.detail,
            status = report.status,
            reporter = ChatPartnerResponse.from(report.reporter),
            message = ReportedMessage.from(report.message),
            processedByName = report.processedBy?.name,
            processedAt = report.processedAt,
            createdAt = report.createdAt,
        )
    }
}
