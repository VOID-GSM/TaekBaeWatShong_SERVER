package com.example.taekbaewatshongserver.domain.user.entity

import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatPartnerResponse
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserTest {

    @Test
    fun `탈퇴하면 개인정보를 지우고 탈퇴한 사용자로 바뀐다`() {
        val user = User(
            id = 3L,
            email = "student@gsm.hs.kr",
            name = "이학생",
            provider = AuthProvider.DATAGSM,
            providerId = "datagsm-3",
            role = Role.STUDENT,
            studentNumber = "2401",
        )
        val now = LocalDateTime.of(2026, 12, 7, 12, 0)

        user.withdraw(now)

        assertTrue(user.isWithdrawn)
        assertEquals(now, user.withdrawnAt)
        assertEquals("탈퇴한 사용자", user.name)
        assertEquals("withdrawn-3@withdrawn.invalid", user.email)
        assertNull(user.providerId)
        assertNull(user.studentNumber)
        assertNull(user.password)
    }

    @Test
    fun `채팅 상대 응답에 탈퇴 여부가 담긴다`() {
        val user = User(id = 3L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        assertFalse(ChatPartnerResponse.from(user).withdrawn)

        user.withdraw(LocalDateTime.of(2026, 12, 7, 12, 0))
        val response = ChatPartnerResponse.from(user)

        assertTrue(response.withdrawn)
        assertEquals("탈퇴한 사용자", response.name)
        assertNull(response.studentNumber)
    }
}
