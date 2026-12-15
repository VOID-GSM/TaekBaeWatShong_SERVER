package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "진행 중인 챗봇 상담")
data class ChatbotActiveSessionResponse(
    @field:Schema(description = "진행 중(ACTIVE)인 상담. 없으면 null")
    val session: ChatbotSessionResponse? = null,
) {
    companion object {
        fun from(session: ChatbotSession?): ChatbotActiveSessionResponse = ChatbotActiveSessionResponse(
            session = session?.let { ChatbotSessionResponse.from(it) },
        )
    }
}
