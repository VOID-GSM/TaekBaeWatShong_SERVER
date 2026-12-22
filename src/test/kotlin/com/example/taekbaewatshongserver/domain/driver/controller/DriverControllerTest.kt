package com.example.taekbaewatshongserver.domain.driver.controller

import com.example.taekbaewatshongserver.domain.driver.service.DriverService
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

// QR 발급 요청 본문 검증만 본다. 길이를 넘긴 값이 DB까지 가면 처리하지 못한 DB 오류(500)가 된다.
class DriverControllerTest {

    private val driverService: DriverService = mock(DriverService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(DriverController(driverService))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    @Test
    fun `택배기사 이름이 255자를 넘으면 400이고 발급하지 않는다`() {
        createQrWith("""{"driverName":"${"김".repeat(256)}","deliveryCompany":"CJ대한통운"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("택배기사 이름은 255자 이하로 입력해 주세요."))

        verifyNoInteractions(driverService)
    }

    @Test
    fun `택배사가 255자를 넘으면 400이다`() {
        createQrWith("""{"driverName":"김택배","deliveryCompany":"${"A".repeat(256)}"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("택배사는 255자 이하로 입력해 주세요."))

        verifyNoInteractions(driverService)
    }

    @Test
    fun `택배기사 이름이 비어 있으면 한국어 문구의 400이다`() {
        createQrWith("""{"driverName":" ","deliveryCompany":"CJ대한통운"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("택배기사 이름을 입력해 주세요."))

        verifyNoInteractions(driverService)
    }

    private fun createQrWith(body: String) = mockMvc.perform(post("/qr").contentType(MediaType.APPLICATION_JSON).content(body))
}
