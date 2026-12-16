package com.example.taekbaewatshongserver.domain.chatbot.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Schema(description = "챗봇 질문 전송 요청")
data class ChatbotMessageSendRequest(
    @field:Schema(description = "질문 내용 (공백만은 불가, 최대 500자). 앞뒤 공백은 제거되어 저장된다.", example = "제 택배 도착했나요?", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 500)
    @field:NotBlank(message = "질문 내용을 입력해주세요.")
    @field:Size(max = 500, message = "질문은 500자까지 입력할 수 있습니다.")
    val content: String,
)
