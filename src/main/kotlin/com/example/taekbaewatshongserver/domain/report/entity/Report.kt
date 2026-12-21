package com.example.taekbaewatshongserver.domain.report.entity

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.*
import java.time.LocalDateTime

@Entity
@Table(name = "reports")
class Report(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parcel_id", nullable = false, unique = true)
    val parcel: Parcel,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    val reporter: User,

    @Column(nullable = false)
    val lostEstimatedAt: LocalDateTime,

    @Column(nullable = false, columnDefinition = "TEXT")
    val content: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var progress: ReportProgress = ReportProgress.RECEIVED,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id")
    var chatRoom: ChatRoom? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),

    @Column(nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now(),
) {
    /** @return 상태가 실제로 바뀌었으면 true. 같은 상태면 수정 시각도 바꾸지 않는다. */
    fun updateProgress(newProgress: ReportProgress): Boolean {
        if (this.progress == newProgress) return false

        this.progress = newProgress
        this.updatedAt = LocalDateTime.now()
        return true
    }
}
