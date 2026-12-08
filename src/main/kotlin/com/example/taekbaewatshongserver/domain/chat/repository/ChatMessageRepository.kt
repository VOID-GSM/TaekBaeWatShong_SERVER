package com.example.taekbaewatshongserver.domain.chat.repository

import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ChatMessageRepository : JpaRepository<ChatMessage, Long> {

    @EntityGraph(attributePaths = ["sender"])
    fun findByRoomOrderByIdDesc(room: ChatRoom, pageable: Pageable): List<ChatMessage>

    @EntityGraph(attributePaths = ["sender"])
    fun findByRoomAndIdLessThanOrderByIdDesc(room: ChatRoom, id: Long, pageable: Pageable): List<ChatMessage>

    fun countByRoomAndSenderNotAndIsReadFalse(room: ChatRoom, sender: User): Long

    @EntityGraph(attributePaths = ["room", "room.participantLow", "room.participantHigh", "sender"])
    fun findWithRoomById(id: Long): ChatMessage?

    /**
     * 더티 체킹은 모든 컬럼을 다시 쓰므로, 숨기는 사이 커밋된 읽음 처리를 되돌리지 않도록 숨김 컬럼만 바꾼다.
     * 영속성 컨텍스트의 메시지는 이전 상태라 비운다.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ChatMessage m set m.hiddenAt = :now where m.id = :id and m.hiddenAt is null")
    fun hideById(@Param("id") id: Long, @Param("now") now: LocalDateTime): Int

    @Query(
        """
        select m.room.id as roomId, count(m) as unreadCount
        from ChatMessage m
        where m.room.id in :roomIds and m.sender.id <> :readerId and m.isRead = false
        group by m.room.id
        """,
    )
    fun countUnreadByRoomIds(
        @Param("roomIds") roomIds: Collection<Long>,
        @Param("readerId") readerId: Long,
    ): List<RoomUnreadCount>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ChatMessage m set m.isRead = true where m.room = :room and m.sender <> :reader and m.isRead = false")
    fun markAllAsReadBy(@Param("room") room: ChatRoom, @Param("reader") reader: User): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatMessage m where m.room.id in :roomIds")
    fun deleteAllByRoomIdIn(@Param("roomIds") roomIds: Collection<Long>): Int
}
