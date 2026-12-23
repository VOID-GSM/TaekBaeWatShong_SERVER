package com.example.taekbaewatshongserver.global.security.email

import com.example.taekbaewatshongserver.domain.auth.dto.response.EmailVerificationSendResponse
import com.example.taekbaewatshongserver.global.exception.EmailVerificationException
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class EmailVerificationControllerTest {

    private val service: EmailVerificationService = mock(EmailVerificationService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(EmailVerificationController(service))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    private fun postJson(path: String, body: String) = mockMvc.perform(
        post(path).contentType(MediaType.APPLICATION_JSON).content(body),
    )

    @Test
    fun `발송에 성공하면 유효 시간과 재발송 대기 시간을 준다`() {
        `when`(service.send("s25000@gsm.hs.kr")).thenReturn(EmailVerificationSendResponse(300, 60))

        postJson("/auth/email/verification", """{"email":"s25000@gsm.hs.kr"}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.expiresInSeconds").value(300))
            .andExpect(jsonPath("$.resendAvailableInSeconds").value(60))
    }

    @Test
    fun `이메일 형식이 틀리면 400이고 메일을 보내지 않는다`() {
        postJson("/auth/email/verification", """{"email":"not-an-email"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("올바른 이메일 형식이 아닙니다."))

        verifyNoInteractions(service)
    }

    @Test
    fun `인증번호가 6자리 숫자가 아니면 400이다`() {
        postJson("/auth/email/verification/confirm", """{"email":"s25000@gsm.hs.kr","code":"12a456"}""")
            .andExpect(status().isBadRequest)

        verifyNoInteractions(service)
    }

    @Test
    fun `확인에 성공하면 204다`() {
        postJson("/auth/email/verification/confirm", """{"email":"s25000@gsm.hs.kr","code":"042517"}""")
            .andExpect(status().isNoContent)

        verify(service).confirm("s25000@gsm.hs.kr", "042517")
    }

    @Test
    fun `인증 오류는 사유 문구와 함께 내려간다`() {
        doThrow(EmailVerificationException.CodeMismatch()).`when`(service).confirm("s25000@gsm.hs.kr", "000000")

        postJson("/auth/email/verification/confirm", """{"email":"s25000@gsm.hs.kr","code":"000000"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("인증번호가 올바르지 않습니다."))
    }
}
