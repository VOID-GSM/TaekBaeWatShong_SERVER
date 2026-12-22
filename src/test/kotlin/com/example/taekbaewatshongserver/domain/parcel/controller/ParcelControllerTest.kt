package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.parcel.service.ParcelEditService
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

// 택배 등록 요청 본문 검증만 본다. 길이를 넘긴 값이 DB까지 가면 "이미 등록된 운송장 번호"(409)로 잘못 안내된다.
class ParcelControllerTest {

    private val parcelService: ParcelService = mock(ParcelService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ParcelController(parcelService, mock(ParcelEditService::class.java)))
        .setControllerAdvice(GlobalExceptionHandler())
        .setCustomArgumentResolvers(AuthenticationPrincipalArgumentResolver())
        .build()

    private val student = User(id = 1L, email = "s@gsm.hs.kr", name = "학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT, studentNumber = "2101")

    @BeforeEach
    fun setUp() {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(student, null, emptyList())
    }

    @AfterEach
    fun tearDown() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `별칭이 255자를 넘으면 400이고 등록하지 않는다`() {
        registerWith("""{"deliveryCompany":"CJ대한통운","invoiceNumber":"123456789012","alias":"${"가".repeat(256)}"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("별칭은 255자 이하로 입력해 주세요."))

        verifyNoInteractions(parcelService)
    }

    @Test
    fun `택배사가 비어 있으면 400이고 등록하지 않는다`() {
        registerWith("""{"deliveryCompany":" ","invoiceNumber":"123456789012"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("택배사를 입력해 주세요."))

        verifyNoInteractions(parcelService)
    }

    @Test
    fun `택배사가 255자를 넘으면 400이다`() {
        registerWith("""{"deliveryCompany":"${"A".repeat(256)}","invoiceNumber":"123456789012"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("택배사는 255자 이하로 입력해 주세요."))

        verifyNoInteractions(parcelService)
    }

    @Test
    fun `운송장 번호가 255자를 넘으면 400이다`() {
        registerWith("""{"deliveryCompany":"CJ대한통운","invoiceNumber":"${"1".repeat(256)}"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("운송장 번호는 255자 이하로 입력해 주세요."))

        verifyNoInteractions(parcelService)
    }

    @Test
    fun `별칭이 정확히 255자면 검증을 통과해 서비스로 넘긴다`() {
        registerWith("""{"deliveryCompany":"CJ대한통운","invoiceNumber":"123456789012","alias":"${"가".repeat(255)}"}""")
            .andExpect(status().isCreated)
    }

    private fun registerWith(body: String) = mockMvc.perform(post("/parcel").contentType(MediaType.APPLICATION_JSON).content(body))
}
