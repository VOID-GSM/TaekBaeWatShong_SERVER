package com.example.taekbaewatshongserver.domain.admin.repository

import com.example.taekbaewatshongserver.domain.admin.entity.AdminInviteCodeUsage
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface AdminInviteCodeUsageRepository : JpaRepository<AdminInviteCodeUsage, Long> {
    // 이 사용자가 쓴 기록과, 이 사용자가 발급한 코드의 기록을 지운다. 코드를 지우기 전에 호출해야 한다.
    @Modifying(flushAutomatically = true)
    @Query(
        """
        delete from AdminInviteCodeUsage u
        where u.usedBy = :user
           or u.inviteCode.id in (select c.id from AdminInviteCode c where c.createdBy = :user)
        """,
    )
    fun deleteAllOf(@Param("user") user: User): Int
}
