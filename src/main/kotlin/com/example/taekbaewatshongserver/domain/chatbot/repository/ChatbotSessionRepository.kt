package com.example.taekbaewatshongserver.domain.chatbot.repository

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ChatbotSessionRepository : JpaRepository<ChatbotSession, Long> {

    // 같은 세션에 연계가 동시에 두 번 와도 방·요약 메시지가 한 번만 생기도록 세션 행을 잠근다.
    // user를 함께 조인하면 users 행까지 잠겨, 별도 트랜잭션으로 도는 ChatRoomCreator의 insert가 외래 키 확인에서 멈춘다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ChatbotSession s where s.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): ChatbotSession?

    @EntityGraph(attributePaths = ["user"])
    fun findWithUserById(id: Long): ChatbotSession?

    @Query("select s.id from ChatbotSession s where s.user = :user order by s.id asc")
    fun findIdsByUser(@Param("user") user: User): List<Long>

    @Query("select s.id from ChatbotSession s where s.user = :user and s.status = :status order by s.id asc")
    fun findIdsByUserAndStatus(@Param("user") user: User, @Param("status") status: ChatbotSessionStatus): List<Long>

    // 반드시 id로만 잠근다. user_id·status 조건으로 잠그면 보조 인덱스를 행보다 먼저 잠가,
    // 행을 먼저 잠그고 status를 바꾸는 연계와 교착된다. 여러 행이라 항상 id 순서로 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ChatbotSession s where s.id in :ids order by s.id asc")
    fun findAllByIdInForUpdate(@Param("ids") ids: Collection<Long>): List<ChatbotSession>

    fun findFirstByUserAndStatusOrderByIdDesc(user: User, status: ChatbotSessionStatus): ChatbotSession?

    @Query(
        """
        select s.assignee.id as assigneeId, count(s) as handoffCount
        from ChatbotSession s
        where s.assignee.id in :assigneeIds
          and s.handedOffAt >= :since
        group by s.assignee.id
        """,
    )
    fun countHandoffsByAssignee(
        @Param("assigneeIds") assigneeIds: Collection<Long>,
        @Param("since") since: LocalDateTime,
    ): List<AssigneeHandoffCount>

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatbotSession s where s.user = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
