package com.example.taekbaewatshongserver.domain.chat.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.*
import java.time.LocalDateTime

@Entity
@Table(
    name = "chat_messages",
    indexes = [
        Index(name = "idx_chat_message_room_id", columnList = "room_id, id"),
    ],
)
class ChatMessage(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id", nullable = false)
    val room: ChatRoom,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_id", nullable = false)
    val sender: User,

    @Column(nullable = false, columnDefinition = "TEXT")
    val content: String,

    @Column(nullable = false)
    var isRead: Boolean = false,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),

    // 기존 행이 있는 테이블에 붙이는 컬럼이라 nullable로 둔다. null이면 숨기지 않은 메시지다.
    var hiddenAt: LocalDateTime? = null,
) {
    val isHidden: Boolean
        get() = hiddenAt != null

    fun markAsRead() {
        this.isRead = true
    }

    companion object {
        const val HIDDEN_CONTENT = "관리자에 의해 가려진 메시지입니다."
    }
}
