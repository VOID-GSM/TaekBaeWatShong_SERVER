package com.example.taekbaewatshongserver.domain.parcel.dto.response

import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ParcelDelegateCandidateListResponseTest {

    private fun gradeAndClass(role: Role, studentNumber: String?): Pair<Int?, Int?> {
        val user = User(id = 1L, email = "user@gsm.hs.kr", name = "김철수", provider = AuthProvider.DATAGSM, role = role, studentNumber = studentNumber)
        val candidate = ParcelDelegateCandidateListResponse.from(listOf(user)).candidates.single()
        return candidate.grade to candidate.classNumber
    }

    @Test
    fun `학생은 학번에서 학년과 반만 꺼내고, 선생님이거나 학번이 네 자리 숫자가 아니면 비운다`() {
        assertEquals(2 to 1, gradeAndClass(Role.STUDENT, "2103"))
        listOf(null, "", "210", "21035", "21a3").forEach { assertEquals(null to null, gradeAndClass(Role.STUDENT, it)) }
        assertEquals(null to null, gradeAndClass(Role.TEACHER, "2103"))
    }
}
