package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "연결할 수 있는 담당자 목록")
data class ChatbotAssigneeListResponse(
    @field:Schema(description = "담당자 목록 (ID 오름차순). 없으면 빈 배열")
    val assignees: List<ChatbotAssigneeResponse>,
) {
    companion object {
        fun from(assignees: List<User>): ChatbotAssigneeListResponse = ChatbotAssigneeListResponse(
            assignees = assignees.map { ChatbotAssigneeResponse.from(it) },
        )
    }
}
