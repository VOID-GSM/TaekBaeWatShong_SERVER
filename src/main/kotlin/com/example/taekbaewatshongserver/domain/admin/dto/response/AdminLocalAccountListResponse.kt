package com.example.taekbaewatshongserver.domain.admin.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "이메일 가입(LOCAL) 계정 검색 결과. 이메일은 유일하므로 0개 또는 1개")
data class AdminLocalAccountListResponse(
    val accounts: List<Account>,
) {
    @Schema(description = "탈퇴하지 않은 이메일 가입(LOCAL) 계정")
    data class Account(
        @field:Schema(description = "계정 ID. 비활성화할 때 쓴다.", example = "42")
        val userId: Long,
        @field:Schema(description = "로그인 이메일", example = "student@gsm.hs.kr")
        val email: String,
        @field:Schema(description = "가입할 때 정한 이름", example = "홍길동")
        val name: String,
        @field:Schema(description = "역할. ADMIN이면 이 기능으로 비활성화할 수 없다.", example = "STUDENT")
        val role: Role,
    ) {
        companion object {
            fun from(user: User): Account = Account(userId = requireNotNull(user.id), email = user.email, name = user.name, role = user.role)
        }
    }

    companion object {
        fun from(users: List<User>): AdminLocalAccountListResponse = AdminLocalAccountListResponse(accounts = users.map { Account.from(it) })
    }
}
