package com.example.taekbaewatshongserver.global.security.oauth

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DataGsmOAuth2UserInfoTest {

    @Test
    fun `student role이 STUDENT_COUNCIL이면 학생회다`() {
        assertTrue(studentInfo(role = "STUDENT_COUNCIL").isStudentCouncil)
    }

    @ParameterizedTest
    @ValueSource(strings = ["GENERAL_STUDENT", "DORMITORY_MANAGER", "GRADUATE", "WITHDRAWN", "student_council", ""])
    fun `student role이 STUDENT_COUNCIL이 아니면 학생회가 아니다`(role: String) {
        assertFalse(studentInfo(role = role).isStudentCouncil)
    }

    @Test
    fun `student 객체에 role이 없으면 학생회가 아니다`() {
        assertFalse(studentInfo(role = null).isStudentCouncil)
    }

    @Test
    fun `student 객체가 없으면 학생회가 아니다`() {
        val info = DataGsmOAuth2UserInfo(mapOf("id" to "1", "email" to "s@gsm.hs.kr", "objectType" to "STUDENT"))

        assertFalse(info.isStudentCouncil)
    }

    @Test
    fun `선생님 계정은 teacher 객체에 STUDENT_COUNCIL이 있어도 학생회가 아니다`() {
        val info = DataGsmOAuth2UserInfo(
            mapOf(
                "id" to "1",
                "email" to "t@gsm.hs.kr",
                "objectType" to "TEACHER",
                "teacher" to mapOf("name" to "김선생", "role" to "STUDENT_COUNCIL"),
            ),
        )

        assertFalse(info.isStudentCouncil)
    }

    @Test
    fun `objectType이 STUDENT가 아니면 student 객체가 학생회여도 학생회가 아니다`() {
        assertFalse(studentInfo(role = "STUDENT_COUNCIL", objectType = "TEACHER").isStudentCouncil)
    }

    private fun studentInfo(role: String?, objectType: String = "STUDENT") = DataGsmOAuth2UserInfo(
        mapOf(
            "id" to "1",
            "email" to "s@gsm.hs.kr",
            "objectType" to objectType,
            "student" to buildMap<String, Any> {
                put("name", "홍길동")
                role?.let { put("role", it) }
            },
        ),
    )
}
