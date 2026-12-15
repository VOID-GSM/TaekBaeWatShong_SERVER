package com.example.taekbaewatshongserver.domain.chatbot.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime

@Entity
@Table(
    name = "chatbot_sessions",
    indexes = [
        Index(name = "idx_chatbot_session_user_status", columnList = "user_id, status"),
        Index(name = "idx_chatbot_session_assignee_handed_off", columnList = "assignee_id, handed_off_at"),
    ],
)
class ChatbotSession(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    val user: User,

    // 네이티브 ENUM은 ddl-auto: update로 값을 추가할 수 없어 enum 컬럼은 모두 VARCHAR로 둔다.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = ChatbotMessage.ENUM_COLUMN_LENGTH, nullable = false)
    var status: ChatbotSessionStatus = ChatbotSessionStatus.ACTIVE,

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = ChatbotMessage.ENUM_COLUMN_LENGTH)
    var handoffTarget: ChatbotHandoffTarget? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    var assignee: User? = null,

    // 채팅방은 양쪽이 모두 탈퇴하면 지워지므로, 삭제 순서에 묶이지 않도록 외래 키 대신 id만 둔다.
    @Column(name = "chat_room_id")
    var chatRoomId: Long? = null,

    var handedOffAt: LocalDateTime? = null,

    var closedAt: LocalDateTime? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    val isActive: Boolean
        get() = status == ChatbotSessionStatus.ACTIVE

    fun isOwnedBy(user: User): Boolean = this.user.id == user.id

    fun handOff(target: ChatbotHandoffTarget, assignee: User, chatRoomId: Long, now: LocalDateTime) {
        requireActive()
        this.status = ChatbotSessionStatus.HANDED_OFF
        this.handoffTarget = target
        this.assignee = assignee
        this.chatRoomId = chatRoomId
        this.handedOffAt = now
    }

    fun close(now: LocalDateTime) {
        requireActive()
        this.status = ChatbotSessionStatus.CLOSED
        this.closedAt = now
    }

    private fun requireActive() {
        if (!isActive) {
            throw ChatbotException.SessionNotActive()
        }
    }
}
