package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.repository.DeviceTokenRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/**
 * 한 사용자의 모든 기기로 Expo 푸시를 보낸다. 알림 목록에 저장하는 택배·신고 알림과, 저장하지 않는 채팅 푸시가 함께 쓴다.
 * 푸시를 끈 사용자에게는 보내지 않고, 무효가 된 토큰은 지운다. 호출한 스레드에서 외부 HTTP를 기다리므로 푸시 전용 실행기에서 부른다.
 */
@Component
class PushSender(
    private val deviceTokenRepository: DeviceTokenRepository,
    private val expoPushClient: ExpoPushClient,
    private val notificationSettingService: NotificationSettingService,
    @Value("\${notification.push.enabled:true}")
    private val enabled: Boolean,
    @Value("\${notification.push.android-channel-id:}")
    androidChannelId: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val channelId = androidChannelId.ifBlank { null }

    /** @param logLabel 로그에서 어떤 푸시인지 알아볼 표시. 예: `notificationId: 3` */
    fun send(recipientId: Long, title: String, body: String, data: Map<String, Any>, logLabel: String) {
        if (!enabled) return
        // 수신을 끈 사용자에게는 푸시만 보내지 않는다. 알림 목록에는 그대로 남는다.
        if (!notificationSettingService.isPushEnabled(recipientId)) return

        val (expoTokens, invalidTokens) = deviceTokenRepository.findAllByOwnerId(recipientId)
            .map { it.deviceToken }
            .partition { ExpoPushClient.isExpoPushToken(it) }

        // 등록 시 형식을 검사하기 전에 저장된 토큰은 Expo로 보내지 않아 DeviceNotRegistered로도 지워지지 않으므로 여기서 지운다.
        if (invalidTokens.isNotEmpty()) {
            deviceTokenRepository.deleteAllByDeviceTokenIn(invalidTokens)
            log.info("[무효 토큰 삭제] Expo 형식이 아닌 토큰 {}개 삭제. recipientId: {}", invalidTokens.size, recipientId)
        }
        if (expoTokens.isEmpty()) return

        val messages = expoTokens.map {
            ExpoPushMessage(
                to = it,
                title = title,
                body = body,
                data = data,
                channelId = channelId,
            )
        }

        val tickets = expoPushClient.send(messages)

        val unregisteredTokens = mutableListOf<String>()
        tickets.zip(expoTokens).forEach { (ticket, token) ->
            when {
                ticket.isOk -> Unit
                ticket.isDeviceNotRegistered -> unregisteredTokens += token
                else -> log.warn(
                    "[푸시 발송 실패] {} | error: {} | message: {}",
                    logLabel,
                    ticket.details?.error,
                    ticket.message,
                )
            }
        }

        if (unregisteredTokens.isNotEmpty()) {
            deviceTokenRepository.deleteAllByDeviceTokenIn(unregisteredTokens)
            log.info("[무효 토큰 삭제] {}개 삭제. recipientId: {}", unregisteredTokens.size, recipientId)
        }

        log.info(
            "[푸시 발송] {} | 대상 기기: {} | 성공: {}",
            logLabel,
            expoTokens.size,
            tickets.count { it.isOk },
        )
    }
}
