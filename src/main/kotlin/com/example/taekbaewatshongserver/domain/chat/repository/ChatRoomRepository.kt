package com.example.taekbaewatshongserver.domain.chat.repository

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ChatRoomRepository : JpaRepository<ChatRoom, Long> {

    @EntityGraph(attributePaths = ["participantLow", "participantHigh"])
    fun findByParticipantLowAndParticipantHigh(participantLow: User, participantHigh: User): ChatRoom?

    @EntityGraph(attributePaths = ["participantLow", "participantHigh"])
    @Query(
        """
        select r from ChatRoom r
        where r.participantLow = :user or r.participantHigh = :user
        order by coalesce(r.lastMessageAt, r.createdAt) desc
        """,
    )
    fun findAllByParticipant(@Param("user") user: User): List<ChatRoom>

    @EntityGraph(attributePaths = ["participantLow", "participantHigh"])
    fun findWithParticipantsById(id: Long): ChatRoom?

    @Query("select r.id from ChatRoom r where r.participantLow.id = :userId or r.participantHigh.id = :userId")
    fun findIdsByParticipantId(@Param("userId") userId: Long): List<Long>

    // 여러 행을 잠그므로 항상 id 순서로 잠가 동시에 잠그는 트랜잭션끼리 교차 대기하지 않게 한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ChatRoom r where r.id in :ids order by r.id asc")
    fun findAllByIdInForUpdate(@Param("ids") ids: Collection<Long>): List<ChatRoom>

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatRoom r where r.id in :ids")
    fun deleteAllByIdIn(@Param("ids") ids: Collection<Long>): Int

    /** 동시에 전송된 메시지의 커밋 순서가 뒤바뀌어도 더 오래된 메시지로 덮어쓰지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query(
        """
        update ChatRoom r
        set r.lastMessage = :lastMessage, r.lastMessageAt = :lastMessageAt
        where r.id = :roomId and (r.lastMessageAt is null or r.lastMessageAt <= :lastMessageAt)
        """,
    )
    fun updateLastMessageIfNewer(
        @Param("roomId") roomId: Long,
        @Param("lastMessage") lastMessage: String,
        @Param("lastMessageAt") lastMessageAt: LocalDateTime,
    ): Int

    /** 숨긴 메시지가 아직 방의 마지막 메시지일 때만 미리보기를 바꾼다. 그 사이 새 메시지가 왔으면 0이다. */
    @Modifying(flushAutomatically = true)
    @Query("update ChatRoom r set r.lastMessage = :preview where r.id = :roomId and r.lastMessageAt = :messageCreatedAt")
    fun replacePreviewIfLast(
        @Param("roomId") roomId: Long,
        @Param("preview") preview: String,
        @Param("messageCreatedAt") messageCreatedAt: LocalDateTime,
    ): Int
}
