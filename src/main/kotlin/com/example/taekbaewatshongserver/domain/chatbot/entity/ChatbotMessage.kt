package com.example.taekbaewatshongserver.domain.chatbot.entity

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

/**
 * 챗봇 상담 메시지. 학생 질문과 챗봇의 최종 답변만 저장한다.
 * 도구 호출과 도구 결과(택배·신고 정보)는 요청 처리 중 메모리에만 두고 저장하지 않는다.
 */
@Entity
@Table(
    name = "chatbot_messages",
    indexes = [Index(name = "idx_chatbot_message_session_id", columnList = "session_id, id")],
)
class ChatbotMessage(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false, updatable = false)
    val session: ChatbotSession,

    // 네이티브 ENUM은 ddl-auto: update로 값을 추가할 수 없어 enum 컬럼은 모두 VARCHAR로 둔다.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = ENUM_COLUMN_LENGTH, nullable = false, updatable = false)
    val role: ChatbotMessageRole,

    @Column(nullable = false, updatable = false, columnDefinition = "TEXT")
    val content: String,

    // 이 답변을 만들려고 LLM에 실제 요청을 한 번 이상 보냈는지. 하루 한도는 이 값으로 센다.
    @Column(nullable = false, updatable = false)
    val llmCalled: Boolean = false,

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = ENUM_COLUMN_LENGTH, updatable = false)
    val fallbackReason: ChatbotFallbackReason? = null,

    @Column(nullable = false, updatable = false)
    val handoffSuggested: Boolean = false,

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = ENUM_COLUMN_LENGTH, updatable = false)
    val handoffTarget: ChatbotHandoffTarget? = null,

    @Column(length = MAX_SUMMARY_LENGTH, updatable = false)
    val handoffSummary: String? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    companion object {
        const val MAX_REPLY_LENGTH = 2000
        const val MAX_SUMMARY_LENGTH = 900
        const val ENUM_COLUMN_LENGTH = 32

        fun question(session: ChatbotSession, content: String): ChatbotMessage = ChatbotMessage(
            session = session,
            role = ChatbotMessageRole.USER,
            content = content,
        )

        fun reply(
            session: ChatbotSession,
            content: String,
            llmCalled: Boolean,
            fallbackReason: ChatbotFallbackReason? = null,
            handoffSuggested: Boolean = false,
            handoffTarget: ChatbotHandoffTarget? = null,
            handoffSummary: String? = null,
        ): ChatbotMessage = ChatbotMessage(
            session = session,
            role = ChatbotMessageRole.ASSISTANT,
            content = content.take(MAX_REPLY_LENGTH),
            llmCalled = llmCalled,
            fallbackReason = fallbackReason,
            handoffSuggested = handoffSuggested,
            handoffTarget = handoffTarget,
            handoffSummary = handoffSummary?.trim()?.take(MAX_SUMMARY_LENGTH)?.ifBlank { null },
        )
    }
}
