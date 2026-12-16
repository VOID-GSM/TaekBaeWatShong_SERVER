package com.example.taekbaewatshongserver.domain.chat.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.*
import java.time.LocalDateTime

@Entity
@Table(
    name = "chat_message_reports",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_chat_message_report_reporter", columnNames = ["message_id", "reporter_id"]),
    ],
    indexes = [
        Index(name = "idx_chat_message_report_status", columnList = "status, id"),
    ],
)
class ChatMessageReport(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "message_id", nullable = false, updatable = false)
    val message: ChatMessage,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reporter_id", nullable = false, updatable = false)
    val reporter: User,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val reason: ChatReportReason,

    @Column(length = MAX_DETAIL_LENGTH, updatable = false)
    val detail: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ChatReportStatus = ChatReportStatus.RECEIVED,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processed_by_id")
    var processedBy: User? = null,

    var processedAt: LocalDateTime? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    /** 접수(RECEIVED)로 되돌리면 처리 전 상태가 되므로 처리자와 처리 시각을 비운다. */
    fun process(newStatus: ChatReportStatus, admin: User, now: LocalDateTime) {
        this.status = newStatus
        if (newStatus == ChatReportStatus.RECEIVED) {
            this.processedBy = null
            this.processedAt = null
        } else {
            this.processedBy = admin
            this.processedAt = now
        }
    }

    companion object {
        const val MAX_DETAIL_LENGTH = 500
    }
}
