package com.example.taekbaewatshongserver.domain.chat.repository

import com.example.taekbaewatshongserver.domain.chat.entity.ChatBlock
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ChatBlockRepository : JpaRepository<ChatBlock, Long> {

    fun findByBlockerAndBlocked(blocker: User, blocked: User): ChatBlock?

    @EntityGraph(attributePaths = ["blocked"])
    fun findAllByBlockerOrderByCreatedAtDescIdDesc(blocker: User): List<ChatBlock>

    /** 차단은 양방향으로 막으므로 누가 차단했든 두 사용자 사이에 차단이 하나라도 있으면 true. */
    @Query(
        """
        select count(b) > 0 from ChatBlock b
        where (b.blocker.id = :userId and b.blocked.id = :otherId)
           or (b.blocker.id = :otherId and b.blocked.id = :userId)
        """,
    )
    fun existsBetween(@Param("userId") userId: Long, @Param("otherId") otherId: Long): Boolean

    @Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from ChatBlock b where b.blocker.id = :userId or b.blocked.id = :userId")
    fun findPairsInvolving(@Param("userId") userId: Long): List<ChatBlockPair>

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatBlock b where b.blocker = :blocker and b.blocked = :blocked")
    fun deleteByPair(@Param("blocker") blocker: User, @Param("blocked") blocked: User): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from ChatBlock b where b.blocker = :user or b.blocked = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
