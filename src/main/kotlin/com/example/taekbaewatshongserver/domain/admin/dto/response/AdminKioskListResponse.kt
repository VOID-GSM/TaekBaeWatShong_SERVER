package com.example.taekbaewatshongserver.domain.admin.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "키오스크 계정 목록")
data class AdminKioskListResponse(
    val kiosks: List<Kiosk>,
) {
    @Schema(description = "키오스크 계정(ADMIN + adminType KIOSK)")
    data class Kiosk(
        @field:Schema(description = "계정 ID. 비활성화할 때 쓴다.", example = "3")
        val userId: Long,
        @field:Schema(description = "가입할 때 정한 이름", example = "기숙사 1층 키오스크")
        val name: String,
        @field:Schema(description = "로그인 이메일", example = "kiosk-dorm1@gsm.hs.kr")
        val email: String,
    ) {
        companion object {
            fun from(user: User): Kiosk = Kiosk(userId = requireNotNull(user.id), name = user.name, email = user.email)
        }
    }

    companion object {
        fun from(users: List<User>): AdminKioskListResponse = AdminKioskListResponse(kiosks = users.map { Kiosk.from(it) })
    }
}
