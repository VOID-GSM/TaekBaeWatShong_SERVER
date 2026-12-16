package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "챗봇 질문 전송 결과")
data class ChatbotReplyResponse(
    @field:Schema(description = "상담 (답변 저장 후 상태)")
    val session: ChatbotSessionResponse,
    @field:Schema(description = "저장된 학생 질문")
    val userMessage: ChatbotMessageResponse,
    @field:Schema(description = "챗봇 답변. 답하지 못했으면 `fallbackReason`이 있는 대체 답변")
    val reply: ChatbotMessageResponse,
) {
    companion object {
        fun of(session: ChatbotSession, userMessage: ChatbotMessage, reply: ChatbotMessage): ChatbotReplyResponse = ChatbotReplyResponse(
            session = ChatbotSessionResponse.from(session),
            userMessage = ChatbotMessageResponse.from(userMessage),
            reply = ChatbotMessageResponse.from(reply),
        )
    }
}
