package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import io.swagger.v3.oas.annotations.media.Schema

@Schema(description = "대리 수령인 검색 결과")
data class ParcelDelegateCandidateListResponse(
    @field:Schema(description = "검색된 사용자 (이름순, 최대 20명)")
    val candidates: List<Candidate>,
) {
    @Schema(name = "ParcelDelegateCandidate", description = "대리 수령인으로 지정할 수 있는 사용자")
    data class Candidate(
        @field:Schema(description = "사용자 ID", example = "2")
        val id: Long,
        @field:Schema(description = "이름", example = "김철수")
        val name: String,
        @field:Schema(description = "역할. STUDENT(학생) / TEACHER(선생님)", example = "STUDENT")
        val role: Role,
        @field:Schema(description = "학번. 이름이 같은 사람을 구분할 때 쓴다. 선생님이거나 학번이 없으면 null", example = "2101")
        val studentNumber: String?,
    )

    companion object {
        fun from(users: List<User>): ParcelDelegateCandidateListResponse = ParcelDelegateCandidateListResponse(
            candidates = users.map { Candidate(id = requireNotNull(it.id), name = it.name, role = it.role, studentNumber = it.studentNumber) },
        )
    }
}
