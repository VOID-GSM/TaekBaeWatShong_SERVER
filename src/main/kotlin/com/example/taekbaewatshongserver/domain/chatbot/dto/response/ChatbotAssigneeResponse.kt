package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "연결할 수 있는 담당자. 학번·이메일은 주지 않는다.")
data class ChatbotAssigneeResponse(
    @field:Schema(description = "담당자 ID. `담당자에게 연결` 요청의 `assigneeId`로 보낸다.", example = "12")
    val id: Long,
    @field:Schema(description = "이름", example = "김택배")
    val name: String,
) {
    companion object {
        fun from(user: User): ChatbotAssigneeResponse = ChatbotAssigneeResponse(
            id = requireNotNull(user.id),
            name = user.name,
        )
    }
}
