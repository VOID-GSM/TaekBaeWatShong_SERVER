package com.example.taekbaewatshongserver.domain.chatbot.dto.response

import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomResponse
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "담당자 연결 결과")
data class ChatbotHandoffResponse(
    @field:Schema(description = "상담 (`status`는 HANDED_OFF)")
    val session: ChatbotSessionResponse,
    @field:Schema(description = "연결된 1:1 채팅방. `room.id`로 채팅 화면을 연다. 첫 연결 직후에는 요약 메시지가 아직 `lastMessage`에 반영되지 않았을 수 있다.")
    val room: ChatRoomResponse,
    @field:Schema(description = "이번 호출 전에 이미 같은 대상에게 연결돼 있었는지 여부. true이면 요약 메시지를 다시 보내지 않았다.", example = "false")
    val alreadyHandedOff: Boolean,
) {
    companion object {
        fun of(session: ChatbotSession, room: ChatRoomResponse, alreadyHandedOff: Boolean): ChatbotHandoffResponse = ChatbotHandoffResponse(
            session = ChatbotSessionResponse.from(session),
            room = room,
            alreadyHandedOff = alreadyHandedOff,
        )
    }
}
