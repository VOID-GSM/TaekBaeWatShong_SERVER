package com.example.taekbaewatshongserver.domain.chatbot.dto.request

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

@Schema(description = "담당자 연결 요청")
data class ChatbotHandoffRequest(
    @field:Schema(description = "연결 대상. STUDENT_AFFAIRS(학생부) / STUDENT_COUNCIL(학생회) / VOID_TEAM(VOID, 서비스 문의)", example = "STUDENT_AFFAIRS", requiredMode = Schema.RequiredMode.REQUIRED)
    val target: ChatbotHandoffTarget,
    @field:Schema(
        description = "담당자에게 보낼 상담 요약 (최대 900자). 생략하거나 비우면 챗봇이 쓴 최근 요약, 그것도 없으면 최근 질문으로 서버가 만든다. 보통 `reply.handoffSuggestion.summary`를 그대로 보낸다.",
        example = "택배가 도착 완료로 나오는데 보관 구역에 없다고 합니다.",
        maxLength = 900,
    )
    @field:Size(max = 900, message = "상담 요약은 900자까지 입력할 수 있습니다.")
    val summary: String? = null,
    @field:Schema(description = "학생이 고른 담당자 ID (`연결할 수 있는 담당자 조회`의 `id`). 생략하면 서버가 고른다.", example = "12")
    val assigneeId: Long? = null,
)
