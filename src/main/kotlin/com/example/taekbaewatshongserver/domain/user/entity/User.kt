package com.example.taekbaewatshongserver.domain.user.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.LocalDateTime

@Entity
// 관리자 행을 FOR UPDATE로 잠글 때 users 전체를 스캔해 모든 행을 잠그지 않도록 관리자 행으로 범위를 좁힌다.
@Table(
    name = "users",
    indexes = [Index(name = "idx_users_role_withdrawn_at", columnList = "role, withdrawn_at")],
)
class User(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,

    @Column(unique = true)
    var email: String,

    var name: String,

    @Enumerated(EnumType.STRING)
    val provider: AuthProvider,

    var providerId: String? = null,

    var password: String? = null,

    @Enumerated(EnumType.STRING)
    var role: Role,

    var studentNumber: String? = null,

    var withdrawnAt: LocalDateTime? = null,

    // ADMIN일 때만 값이 있다. 유형 구분 전에 등록된 관리자는 null이며 수동으로 분류해야 한다.
    @Enumerated(EnumType.STRING)
    var adminType: AdminType? = null,

    // DataGSM 로그인할 때마다 student.role == "STUDENT_COUNCIL"로 다시 맞춘다. 기존 행이 있는 테이블이라 nullable로 두고 null은 false로 본다.
    var studentCouncil: Boolean? = null,
) {
    val isWithdrawn: Boolean
        get() = withdrawnAt != null

    val isStaffAdmin: Boolean
        get() = role == Role.ADMIN && adminType == AdminType.STAFF

    val isKiosk: Boolean
        get() = role == Role.ADMIN && adminType == AdminType.KIOSK

    val isStudentCouncil: Boolean
        get() = role == Role.STUDENT && studentCouncil == true

    fun promoteToAdmin(adminType: AdminType?) {
        this.role = Role.ADMIN
        this.adminType = adminType
    }

    /**
     * 채팅·스캔 기록에서 상대에게 "탈퇴한 사용자"로 보이도록 행은 남기고 개인정보만 지운다.
     * 이메일은 유일해야 하므로 원래 주소 대신 다시 겹치지 않는 값으로 바꾼다. 원래 주소로 다시 로그인하면 새 계정이 만들어진다.
     */
    fun withdraw(now: LocalDateTime) {
        this.name = WITHDRAWN_NAME
        this.email = "withdrawn-${requireNotNull(id)}@withdrawn.invalid"
        this.password = null
        this.providerId = null
        this.studentNumber = null
        this.studentCouncil = null
        this.withdrawnAt = now
    }

    companion object {
        const val WITHDRAWN_NAME = "탈퇴한 사용자"
    }
}
