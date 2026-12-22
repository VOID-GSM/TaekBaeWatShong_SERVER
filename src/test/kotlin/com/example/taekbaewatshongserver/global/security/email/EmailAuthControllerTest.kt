package com.example.taekbaewatshongserver.global.security.email

import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

// 가입 요청 검증만 본다. 길이를 넘긴 값이 DB까지 가면 "이미 가입된 이메일"(409)로 잘못 안내된다.
// 이 컨트롤러는 ResponseStatusException을 던지므로 응답 본문에 사유 문구가 없어 상태 코드만 확인한다.
class EmailAuthControllerTest {

    private val emailAuthService: EmailAuthService = mock(EmailAuthService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(EmailAuthController(emailAuthService))
        .build()

    @Test
    fun `회원가입 이름이 255자를 넘으면 400이고 가입하지 않는다`() {
        signUpWith("/auth/email/signup", email = "s25000@gsm.hs.kr", name = "홍".repeat(256), extra = ""","role":"TEACHER"""")
            .andExpect(status().isBadRequest)

        verifyNoInteractions(emailAuthService)
    }

    @Test
    fun `회원가입 이메일이 255자를 넘으면 400이고 가입하지 않는다`() {
        signUpWith("/auth/email/signup", email = "a".repeat(250) + "@gsm.hs.kr", name = "홍길동", extra = ""","role":"TEACHER"""")
            .andExpect(status().isBadRequest)

        verifyNoInteractions(emailAuthService)
    }

    @Test
    fun `관리자 가입 이름이 255자를 넘으면 400이고 가입하지 않는다`() {
        signUpWith("/auth/email/admin/signup", email = "admin@gsm.hs.kr", name = "관".repeat(256), extra = ""","inviteCode":"K7Q2-M9XA"""")
            .andExpect(status().isBadRequest)

        verifyNoInteractions(emailAuthService)
    }

    @Test
    fun `관리자 가입 이메일이 255자를 넘으면 400이고 가입하지 않는다`() {
        signUpWith("/auth/email/admin/signup", email = "a".repeat(250) + "@gsm.hs.kr", name = "관리자", extra = ""","inviteCode":"K7Q2-M9XA"""")
            .andExpect(status().isBadRequest)

        verifyNoInteractions(emailAuthService)
    }

    @Test
    fun `이름이 정확히 255자면 검증을 통과해 서비스로 넘긴다`() {
        signUpWith("/auth/email/signup", email = "s25000@gsm.hs.kr", name = "홍".repeat(255), extra = ""","role":"TEACHER"""")
            .andExpect(status().isOk)
    }

    private fun signUpWith(path: String, email: String, name: String, extra: String) = mockMvc.perform(
        post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"email":"$email","password":"password1234","name":"$name"$extra}"""),
    )
}
