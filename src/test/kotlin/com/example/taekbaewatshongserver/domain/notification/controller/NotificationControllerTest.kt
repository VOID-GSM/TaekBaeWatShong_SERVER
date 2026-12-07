package com.example.taekbaewatshongserver.domain.notification.controller

import com.example.taekbaewatshongserver.domain.notification.service.DeviceTokenService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationSettingService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.MediaType
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class NotificationControllerTest {

    private val notificationSettingService: NotificationSettingService = mock(NotificationSettingService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(
            NotificationController(
                mock(NotificationService::class.java),
                mock(DeviceTokenService::class.java),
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
}
