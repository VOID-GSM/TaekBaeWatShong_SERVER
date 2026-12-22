package com.example.taekbaewatshongserver.domain.notification.controller

import com.example.taekbaewatshongserver.domain.notification.service.DeviceTokenService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationSettingService
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationControllerTest {

    private val notificationService: NotificationService = mock(NotificationService::class.java)
    private val notificationSettingService: NotificationSettingService = mock(NotificationSettingService::class.java)
    private val deviceTokenService: DeviceTokenService = mock(DeviceTokenService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(
            NotificationController(
                notificationService,
                deviceTokenService,
                notificationSettingService,
            ),
        )
        .setCustomArgumentResolvers(AuthenticationPrincipalArgumentResolver())
        .build()

    @Test
    fun `pushEnabled 타입이 틀리면 message 형식의 400으로 응답한다`() {
        mockMvc.perform(
            patch("/notification/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"pushEnabled": "abc"}"""),
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("요청 본문을 읽을 수 없습니다. JSON 형식과 값의 타입을 확인해주세요."))

        verifyNoInteractions(notificationSettingService)
    }

    @Test
    fun `요청 본문이 없으면 message 형식의 400으로 응답한다`() {
        mockMvc.perform(patch("/notification/settings").contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").exists())

        verifyNoInteractions(notificationSettingService)
    }

    @Test
    fun `디바이스 토큰이 255자를 넘으면 400이고 등록하지 않는다`() {
        mockMvc.perform(
            post("/notification/token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"deviceToken": "ExponentPushToken[${"x".repeat(240)}]", "platform": "ANDROID"}"""),
        )
            .andExpect(status().isBadRequest)

        verifyNoInteractions(deviceTokenService)
    }

    @Test
    fun `지울 알림 ID 목록이 비어 있으면 400이고 아무것도 지우지 않는다`() {
        mockMvc.perform(
            delete("/notification")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"notificationIds": []}"""),
        )
            .andExpect(status().isBadRequest)

        verifyNoInteractions(notificationService)
    }

    @Test
    fun `본문 없이 알림 삭제를 보내면 ID 없이 전체 삭제로 넘긴다`() {
        val user = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(user, null, emptyList())
        try {
            mockMvc.perform(delete("/notification"))
                .andExpect(status().isOk)
        } finally {
            SecurityContextHolder.clearContext()
        }

        val calls = mockingDetails(notificationService).invocations.filter { it.method.name == "deleteAll" }
        assertEquals(1, calls.size)
        assertNull(calls.single().arguments[1])
    }
}
