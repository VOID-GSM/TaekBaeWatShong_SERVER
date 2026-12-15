package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "챗봇 상담")
data class ChatbotSessionResponse(
    @field:Schema(description = "상담 ID", example = "1")
    val id: Long,
    @field:Schema(description = "상담 상태. ACTIVE(진행 중) / HANDED_OFF(담당자에게 연결됨) / CLOSED(새 상담 시작으로 종료됨)", example = "ACTIVE")
    val status: ChatbotSessionStatus,
    @field:Schema(description = "지금 담당자 연결을 요청할 수 있는지 여부 (`status`가 ACTIVE일 때만 true). 이 값으로 \"담당자 연결\" 버튼을 켠다.", example = "true")
    val handoffAvailable: Boolean,
    @field:Schema(description = "연결된 대상. STUDENT_AFFAIRS(학생부) / STUDENT_COUNCIL(학생회) / VOID_TEAM(VOID, 서비스 문의). HANDED_OFF일 때만 값이 있고 그 외 null", example = "STUDENT_AFFAIRS")
    val handoffTarget: ChatbotHandoffTarget? = null,
    @field:Schema(description = "연결된 1:1 채팅방 ID (`/chat/rooms/{roomId}`). HANDED_OFF일 때만 값이 있고 그 외 null", example = "7")
    val chatRoomId: Long? = null,
    @field:Schema(description = "담당자에게 연결된 시각. HANDED_OFF일 때만 값이 있고 그 외 null", example = "2026-12-15T10:05:00")
    val handedOffAt: LocalDateTime? = null,
    @field:Schema(description = "상담이 종료된 시각. CLOSED일 때만 값이 있고 그 외 null", example = "2026-12-15T11:00:00")
    val closedAt: LocalDateTime? = null,
    @field:Schema(description = "상담 시작 시각", example = "2026-12-15T10:00:00")
    val createdAt: LocalDateTime,
) {
    companion object {
        fun from(session: ChatbotSession): ChatbotSessionResponse = ChatbotSessionResponse(
            id = session.id,
            status = session.status,
            handoffAvailable = session.status == ChatbotSessionStatus.ACTIVE,
            handoffTarget = session.handoffTarget,
            chatRoomId = session.chatRoomId,
            handedOffAt = session.handedOffAt,
            closedAt = session.closedAt,
            createdAt = session.createdAt,
        )
    }
}
