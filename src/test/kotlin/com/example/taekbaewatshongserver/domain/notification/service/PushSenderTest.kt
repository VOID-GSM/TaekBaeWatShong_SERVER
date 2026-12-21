package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.entity.DevicePlatform
import com.example.taekbaewatshongserver.domain.notification.entity.DeviceToken
import com.example.taekbaewatshongserver.domain.notification.repository.DeviceTokenRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import kotlin.test.assertEquals

class PushSenderTest {

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val deviceTokenRepository: DeviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val expoPushClient: ExpoPushClient = mock(ExpoPushClient::class.java)
    private val notificationSettingService: NotificationSettingService = mock(NotificationSettingService::class.java)

    private fun sender(enabled: Boolean = true) = PushSender(deviceTokenRepository, expoPushClient, notificationSettingService, enabled, "")

    private fun token(value: String) = DeviceToken(deviceToken = value, platform = DevicePlatform.ANDROID, owner = owner)

    private fun send(sender: PushSender) = sender.send(1L, "새 메시지", "새 메시지가 도착했습니다.", mapOf("type" to "CHAT_MESSAGE", "roomId" to 5L), "chatMessageId: 9")

    @Test
    fun `푸시를 꺼 둔 서버나 수신을 끈 사용자에게는 보내지 않는다`() {
        send(sender(enabled = false))
        verifyNoInteractions(notificationSettingService, deviceTokenRepository, expoPushClient)

        `when`(notificationSettingService.isPushEnabled(1L)).thenReturn(false)
        send(sender())
        verifyNoInteractions(deviceTokenRepository, expoPushClient)
    }

    @Test
    fun `Expo 토큰에만 같은 데이터로 보내고 형식이 틀리거나 등록이 풀린 토큰은 지운다`() {
        `when`(notificationSettingService.isPushEnabled(1L)).thenReturn(true)
        `when`(deviceTokenRepository.findAllByOwnerId(1L)).thenReturn(
            listOf(token("ExponentPushToken[a]"), token("fcm-raw-token"), token("ExponentPushToken[b]")),
        )
        val sent = mutableListOf<ExpoPushMessage>()
        `when`(expoPushClient.send(anyList())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            sent += invocation.arguments[0] as List<ExpoPushMessage>
            listOf(
                ExpoPushTicket(status = "ok"),
                ExpoPushTicket(status = "error", details = ExpoPushTicket.Details(error = "DeviceNotRegistered")),
            )
        }

        send(sender())

        assertEquals(listOf("ExponentPushToken[a]", "ExponentPushToken[b]"), sent.map { it.to })
        assertEquals(setOf(mapOf("type" to "CHAT_MESSAGE", "roomId" to 5L)), sent.map { it.data }.toSet())
        assertEquals(setOf("새 메시지가 도착했습니다."), sent.map { it.body }.toSet())
        verify(deviceTokenRepository).deleteAllByDeviceTokenIn(listOf("fcm-raw-token"))
        verify(deviceTokenRepository).deleteAllByDeviceTokenIn(listOf("ExponentPushToken[b]"))
    }
}
