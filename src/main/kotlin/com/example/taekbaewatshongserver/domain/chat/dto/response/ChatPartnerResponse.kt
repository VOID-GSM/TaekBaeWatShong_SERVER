package com.example.taekbaewatshongserver.domain.chat.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "채팅 상대")
data class ChatPartnerResponse(
    @field:Schema(description = "사용자 ID", example = "2")
    val id: Long,
    @field:Schema(description = "이름", example = "김택배")
    val name: String,
    @field:Schema(description = "역할. STUDENT(학생) / TEACHER(선생님) / ADMIN(관리자). 학생·선생님에게 보이는 ADMIN은 항상 학생생활안전부 관리자다.", example = "ADMIN")
    val role: Role,
    @field:Schema(description = "관리자 유형. role이 ADMIN이면 STAFF(학생생활안전부), 아니면 null", example = "STAFF")
    val adminType: AdminType? = null,
    @field:Schema(description = "학번 (학생이 아니거나 없으면 null). 학생회 상담방(COUNCIL)에서는 서로의 학번을 보여주지 않으므로 null")
    val studentNumber: String? = null,
    @field:Schema(description = "탈퇴한 사용자인지 여부. true이면 이름이 \"탈퇴한 사용자\"로 오고 메시지를 보낼 수 없다.", example = "false")
    val withdrawn: Boolean = false,
    @field:Schema(description = "VOID(서비스 개발팀) 계정인지 여부. 이 계정도 role ADMIN·adminType STAFF라서, 앱은 이 값으로 학생생활안전부 선생님과 구분해 보여 준다.", example = "false")
    val voidTeam: Boolean = false,
) {
    companion object {
        fun from(user: User, hideStudentNumber: Boolean = false, voidTeam: Boolean = false): ChatPartnerResponse = ChatPartnerResponse(
            id = requireNotNull(user.id),
            name = user.name,
            role = user.role,
            adminType = user.adminType,
            studentNumber = if (hideStudentNumber) null else user.studentNumber,
            withdrawn = user.isWithdrawn,
            voidTeam = voidTeam,
        )
    }
}
