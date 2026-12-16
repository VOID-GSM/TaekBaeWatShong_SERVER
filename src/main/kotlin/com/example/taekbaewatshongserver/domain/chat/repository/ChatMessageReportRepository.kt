package com.example.taekbaewatshongserver.domain.chat.repository

import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessageReport
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ChatMessageReportRepository : JpaRepository<ChatMessageReport, Long> {

    fun existsByMessageAndReporter(message: ChatMessage, reporter: User): Boolean

    @EntityGraph(attributePaths = ["message", "message.sender", "reporter", "processedBy"])
    fun findAllByOrderByIdDesc(): List<ChatMessageReport>

    @EntityGraph(attributePaths = ["message", "message.sender", "reporter", "processedBy"])
    fun findAllByStatusOrderByIdDesc(status: ChatReportStatus): List<ChatMessageReport>

    @EntityGraph(attributePaths = ["message", "message.sender", "reporter", "processedBy"])
    fun findWithDetailsById(id: Long): ChatMessageReport?

    /** 채팅방을 지울 때 외래 키를 거스르지 않도록 그 방 메시지에 대한 신고를 메시지보다 먼저 지운다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from ChatMessageReport r where r.message.id in (select m.id from ChatMessage m where m.room.id in :roomIds)")
    fun deleteAllByRoomIdIn(@Param("roomIds") roomIds: Collection<Long>): Int
}
