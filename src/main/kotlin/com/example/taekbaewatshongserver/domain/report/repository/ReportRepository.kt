package com.example.taekbaewatshongserver.domain.report.repository

import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ReportRepository : JpaRepository<Report, Long> {

    fun existsByParcel(parcel: Parcel): Boolean

    @EntityGraph(attributePaths = ["parcel", "reporter"])
    fun findWithParcelAndReporterById(id: Long): Report?

    /**
     * 처리 상태 변경과 상태 변경 알림 생성이 같은 신고를 차례로 다루도록 행을 잠가 읽는다.
     * 택배·사용자 행까지 잠그지 않도록 연관은 fetch join하지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Report r where r.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Report?

    @EntityGraph(attributePaths = ["parcel", "chatRoom"])
    fun findAllByReporterOrderByCreatedAtDesc(reporter: User): List<Report>

    @EntityGraph(attributePaths = ["parcel", "reporter", "chatRoom"])
    fun findAllByOrderByCreatedAtDesc(): List<Report>

    @EntityGraph(attributePaths = ["parcel", "reporter", "chatRoom"])
    fun findAllByProgressOrderByCreatedAtDesc(progress: ReportProgress): List<Report>

    /** 동시에 채팅을 시작해도 먼저 연결한 채팅방을 덮어쓰지 않는다. 0이면 다른 요청이 이미 연결했다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update Report r
        set r.chatRoom = :room, r.updatedAt = :now
        where r.id = :id and r.chatRoom is null
        """,
    )
    fun linkChatRoomIfAbsent(
        @Param("id") id: Long,
        @Param("room") room: ChatRoom,
        @Param("now") now: LocalDateTime,
    ): Int

    @Modifying(flushAutomatically = true)
    @Query(
        """
        delete from Report r
        where r.reporter = :user
           or r.parcel.id in (select p.id from Parcel p where p.owner = :user)
        """,
    )
    fun deleteAllOf(@Param("user") user: User): Int

    /** 지우는 채팅방을 가리키는 신고가 외래 키에 걸리지 않도록 연결만 끊는다. 신고는 남는다. */
    @Modifying(flushAutomatically = true)
    @Query("update Report r set r.chatRoom = null where r.chatRoom.id in :roomIds")
    fun unlinkChatRooms(@Param("roomIds") roomIds: Collection<Long>): Int
}
