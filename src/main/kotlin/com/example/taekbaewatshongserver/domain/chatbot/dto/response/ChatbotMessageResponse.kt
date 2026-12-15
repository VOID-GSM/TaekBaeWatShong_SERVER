package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "챗봇 상담 메시지")
data class ChatbotMessageResponse(
    @field:Schema(description = "메시지 ID", example = "15")
    val id: Long,
    @field:Schema(description = "보낸 쪽. USER(학생) / ASSISTANT(챗봇)", example = "ASSISTANT")
    val role: ChatbotMessageRole,
    @field:Schema(description = "메시지 내용", example = "운동화 택배는 A 구역(1번 선반 - 1단)에 보관 중이에요.")
    val content: String,
    @field:Schema(
        description = "대체 답변인 이유. 챗봇이 답하지 못해 고정 문구로 답했을 때만 값이 있고, 학생 메시지와 정상 답변은 null. " +
            "NOT_CONFIGURED(챗봇 미설정) / DAILY_LIMIT(오늘 질문 한도 초과) / RATE_LIMITED(외부 서비스 요청 한도 또는 서비스 전체 하루 호출 한도) / TIMEOUT(시간 초과) / " +
            "UPSTREAM_ERROR(외부 서비스 오류) / INVALID_RESPONSE(응답 형식 오류) / TOOL_LIMIT(답변을 끝내지 못함)",
        example = "TIMEOUT",
    )
    val fallbackReason: ChatbotFallbackReason? = null,
    @field:Schema(description = "담당자 연결 권유. 연결을 권한 챗봇 메시지만 값이 있고 그 외 null. 지금 연결 버튼을 켤지는 `session.handoffAvailable`로 판단한다.")
    val handoffSuggestion: HandoffSuggestion? = null,
    @field:Schema(description = "보낸 시각", example = "2026-12-15T10:01:00")
    val createdAt: LocalDateTime,
) {
    @Schema(description = "담당자 연결 권유")
    data class HandoffSuggestion(
        @field:Schema(description = "챗봇이 고른 연결 대상. 대체 답변이면 보통 null(학생이 고른다)이지만, 같은 질문에서 챗봇이 연결을 권한 뒤 실패했으면 그 대상이 온다", example = "STUDENT_AFFAIRS")
        val target: ChatbotHandoffTarget? = null,
        @field:Schema(description = "챗봇이 쓴 상담 요약 (최대 900자). 대체 답변이면 보통 null이지만, 같은 질문에서 챗봇이 연결을 권한 뒤 실패했으면 그 요약이 온다", example = "택배가 도착 완료로 나오는데 보관 구역에 없다고 합니다.")
        val summary: String? = null,
    )

    companion object {
        fun from(message: ChatbotMessage): ChatbotMessageResponse = ChatbotMessageResponse(
            id = message.id,
            role = message.role,
            content = message.content,
            fallbackReason = message.fallbackReason,
            handoffSuggestion = if (message.handoffSuggested) {
                HandoffSuggestion(target = message.handoffTarget, summary = message.handoffSummary)
            } else {
                null
            },
            createdAt = message.createdAt,
        )
    }
}
