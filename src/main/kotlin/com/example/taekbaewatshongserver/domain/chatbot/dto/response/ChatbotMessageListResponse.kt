package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "챗봇 상담 메시지 목록")
data class ChatbotMessageListResponse(
    @field:Schema(description = "상담")
    val session: ChatbotSessionResponse,
    @field:Schema(description = "메시지 목록 (오래된 것 먼저)")
    val messages: List<ChatbotMessageResponse>,
) {
    companion object {
        fun of(session: ChatbotSession, messages: List<ChatbotMessage>): ChatbotMessageListResponse = ChatbotMessageListResponse(
            session = ChatbotSessionResponse.from(session),
            messages = messages.map { ChatbotMessageResponse.from(it) },
        )
    }
}
