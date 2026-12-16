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
        @field:Schema(description = "학년. 이름이 같은 사람을 구분할 때 쓴다. 선생님이거나 학번이 없으면 null", example = "2")
        val grade: Int?,
        @field:Schema(description = "반. 선생님이거나 학번이 없으면 null", example = "1")
        val classNumber: Int?,
    ) {
        companion object {
            // 누구나 검색할 수 있으므로 학번(학년·반·번호 2자리) 전체를 내려 주지 않고 학년과 반만 꺼낸다.
            fun from(user: User): Candidate {
                val studentNumber = user.studentNumber?.takeIf { user.role == Role.STUDENT && STUDENT_NUMBER.matches(it) }
                return Candidate(
                    id = requireNotNull(user.id),
                    name = user.name,
                    role = user.role,
                    grade = studentNumber?.get(0)?.digitToInt(),
                    classNumber = studentNumber?.get(1)?.digitToInt(),
                )
            }

            private val STUDENT_NUMBER = Regex("[0-9]{4}")
        }
    }

    companion object {
        fun from(users: List<User>): ParcelDelegateCandidateListResponse = ParcelDelegateCandidateListResponse(
            candidates = users.map { Candidate.from(it) },
        )
    }
}
