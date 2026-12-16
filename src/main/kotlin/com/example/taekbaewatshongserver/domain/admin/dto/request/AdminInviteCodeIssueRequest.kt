package com.example.taekbaewatshongserver.domain.admin.dto.request

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "관리자 초대 코드 발급 요청")
data class AdminInviteCodeIssueRequest(
    @field:Schema(
        description = "이 코드로 관리자 등록할 수 있는 인원 (1~20). 생략하면 1명이다.",
        example = "3",
        minimum = "1",
        maximum = "20",
        defaultValue = "1",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED,
    )
    val maxUses: Int? = null,
    @field:Schema(
        description = "이 코드로 등록할 관리자 유형. DRIVER(택배기사) / STAFF(학생생활안전부) / KIOSK(택배함 키오스크). 학생·선생님의 1:1 채팅 상대는 STAFF 관리자만 될 수 있다.",
        example = "STAFF",
        requiredMode = Schema.RequiredMode.REQUIRED,
    )
    val adminType: AdminType? = null,
)
