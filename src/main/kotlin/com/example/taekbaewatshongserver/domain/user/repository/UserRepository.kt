package com.example.taekbaewatshongserver.domain.user.repository

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Slice
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface UserRepository : JpaRepository<User, Long> {
    fun findByEmail(email: String): User?
    fun existsByEmail(email: String): Boolean

    fun existsByIdAndWithdrawnAtIsNull(id: Long): Boolean

    // 관리자의 이메일 가입 계정 찾기. 이메일은 유일하므로 단건이다.
    fun findByEmailAndProviderAndWithdrawnAtIsNull(email: String, provider: AuthProvider): User?

    fun existsByRoleAndWithdrawnAtIsNull(role: Role): Boolean

    // 챗봇 연계 후보(학생부): 탈퇴하지 않은 관리자 중 유형이 일치하는 사람
    fun findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(role: Role, adminType: AdminType): List<User>

    // 챗봇 연계 후보(학생회): 탈퇴하지 않은 학생회 학생
    fun findAllByRoleAndStudentCouncilTrueAndWithdrawnAtIsNullOrderByIdAsc(role: Role): List<User>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): User?

    // 여러 행을 잠그므로 항상 id 순서로 잠가 동시에 잠그는 트랜잭션끼리 교차 대기하지 않게 한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.role = :role and u.withdrawnAt is null order by u.id asc")
    fun findAllActiveByRoleForUpdate(@Param("role") role: Role): List<User>

    // 스냅샷이 아닌 최신 커밋 상태를 읽어야 하므로 공유 잠금으로 읽는다. 여러 행이라 id 순서로 잠근다.
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id in :ids order by u.id asc")
    fun findAllByIdInForShare(@Param("ids") ids: Collection<Long>): List<User>

    // 대리 수령인 검색. 누구나 쓸 수 있으므로 학번은 일부만으로 훑어볼 수 없게 전체가 일치할 때만 찾는다.
    // 채팅에서 어느 한쪽이라도 차단한 사이면 나오지 않는다.
    @Query(
        """
        select u from User u
        where u.id <> :userId
          and u.withdrawnAt is null
          and u.role in :roles
          and (locate(:keyword, u.name) > 0 or u.studentNumber = :keyword)
          and not exists (
            select b.id from ChatBlock b
            where (b.blocker.id = :userId and b.blocked.id = u.id)
               or (b.blocker.id = u.id and b.blocked.id = :userId)
          )
        order by u.name asc, u.studentNumber asc, u.id asc
        """,
    )
    fun searchParcelDelegates(
        @Param("userId") userId: Long,
        @Param("roles") roles: Collection<Role>,
        @Param("keyword") keyword: String,
        pageable: Pageable,
    ): List<User>

    @Query(
        """
        select u from User u
        where u.id <> :userId
          and u.withdrawnAt is null
          and (
            u.role in :roles
            or (
              u.role = :dataGsmOnlyRole
              and u.provider = com.example.taekbaewatshongserver.domain.user.entity.AuthProvider.DATAGSM
            )
          )
          and (
            u.role <> com.example.taekbaewatshongserver.domain.user.entity.Role.ADMIN
            or u.adminType = com.example.taekbaewatshongserver.domain.user.entity.AdminType.STAFF
          )
          and (u.name like :pattern or u.studentNumber like :pattern)
        order by u.name asc, u.id asc
        """,
    )
    fun findChatPartners(
        @Param("userId") userId: Long,
        @Param("roles") roles: Collection<Role>,
        @Param("dataGsmOnlyRole") dataGsmOnlyRole: Role?,
        @Param("pattern") pattern: String,
        pageable: Pageable,
    ): Slice<User>
}
