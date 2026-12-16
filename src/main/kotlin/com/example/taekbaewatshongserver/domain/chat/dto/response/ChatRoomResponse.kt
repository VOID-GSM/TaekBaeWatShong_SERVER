package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "채팅방")
data class ChatRoomResponse(
    @field:Schema(description = "채팅방 ID", example = "1")
    val id: Long,
    @field:Schema(description = "채팅방 종류. STAFF(학생생활안전부 관리자 ↔ 학생·선생님) / CLIENT(학생 ↔ 선생님) / COUNCIL(학생 ↔ 학생회 학생, 챗봇 연결로만 생김. 둘 다 학생이면 서로의 학번은 null. 한쪽이 나중에 관리자가 되어도 종류는 COUNCIL로 남고 STAFF 방처럼 동작한다)", example = "STAFF")
    val type: ChatRoomType,
    @field:Schema(description = "대화 상대")
    val partner: ChatPartnerResponse,
    @field:Schema(description = "마지막 메시지 미리보기 (최대 200자, 메시지가 없으면 null)", example = "택배 어디에 두셨나요?")
    val lastMessage: String? = null,
    @field:Schema(description = "마지막 메시지 시각 (메시지가 없으면 null)", example = "2026-11-09T14:30:00")
    val lastMessageAt: LocalDateTime? = null,
    @field:Schema(description = "이 방의 안 읽은 메시지 수 (새로 만든 방은 0)", example = "2")
    val unreadCount: Int = 0,
    @field:Schema(description = "채팅방 생성 시각", example = "2026-11-01T10:00:00")
    val createdAt: LocalDateTime,
    @field:Schema(description = "나와 상대 사이에 차단이 있는지 여부(누가 차단했든). true이면 이 방에서 메시지를 주고받을 수 없다.", example = "false")
    val blocked: Boolean = false,
    @field:Schema(description = "내가 상대를 차단했는지 여부. true이면 차단 해제 메뉴를 보여준다.", example = "false")
    val blockedByMe: Boolean = false,
) {
    companion object {
        fun of(
            room: ChatRoom,
            viewer: User,
            unreadCount: Int = 0,
            blockState: ChatBlockState = ChatBlockState.NONE,
            partnerIsVoidTeam: Boolean = false,
        ): ChatRoomResponse = ChatRoomResponse(
            id = room.id,
            type = room.type,
            // 학생끼리인 학생회 상담방에서는 서로의 학번을 보여주지 않는다.
            partner = ChatPartnerResponse.from(
                user = room.partnerOf(viewer),
                hideStudentNumber = room.appliesCouncilRules,
                voidTeam = partnerIsVoidTeam,
            ),
            lastMessage = room.lastMessage,
            lastMessageAt = room.lastMessageAt,
            unreadCount = unreadCount,
            createdAt = room.createdAt,
            blocked = blockState.blocked,
            blockedByMe = blockState.blockedByMe,
        )
    }
}
