package com.example.taekbaewatshongserver.domain.report.controller

import com.example.taekbaewatshongserver.domain.report.service.ReportService
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

// 분실 신고 요청 본문 검증만 본다. 설명이 TEXT 컬럼을 넘겨 DB 오류가 나면 "이미 분실 신고된 택배"(409)로 잘못 안내된다.
class ReportControllerTest {

    private val reportService: ReportService = mock(ReportService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ReportController(reportService))
        .setControllerAdvice(GlobalExceptionHandler())
        .setCustomArgumentResolvers(AuthenticationPrincipalArgumentResolver())
        .build()

    @Test
    fun `분실 상황 설명이 비어 있으면 400이고 접수하지 않는다`() {
        createWith(" ")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("분실 상황 설명을 입력해 주세요."))

        verifyNoInteractions(reportService)
    }

    @Test
    fun `분실 상황 설명이 1000자를 넘으면 400이고 접수하지 않는다`() {
        createWith("가".repeat(1001))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("분실 상황 설명은 1000자 이하로 입력해 주세요."))

        verifyNoInteractions(reportService)
    }

    private fun createWith(content: String) = mockMvc.perform(
        post("/report")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"invoiceNumber":"123456789012","lostEstimatedAt":"2026-11-08T18:00:00","content":"$content"}"""),
    )
}
