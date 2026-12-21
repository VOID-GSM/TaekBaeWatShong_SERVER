package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.global.config.TaskExecutionConfig
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 알림 저장 트랜잭션이 커밋된 뒤 푸시 전용 실행기([TaskExecutionConfig.PUSH_TASK_EXECUTOR])에서 수신자의 모든 기기로 푸시를 보낸다.
 * 발송이 실패해도 알림 저장이나 택배 처리에는 영향이 없다.
 */
@Component
class PushNotificationListener(
    private val pushSender: PushSender,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async(TaskExecutionConfig.PUSH_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun handleNotificationCreated(event: NotificationCreatedEvent) {
        try {
            pushSender.send(
                recipientId = event.recipientId,
                title = event.title,
                body = event.message,
                data = buildMap {
                    put("notificationId", event.notificationId)
                    put("type", event.type.name)
                    put("parcelId", event.parcelId)
                    event.reportId?.let { put("reportId", it) }
                },
                logLabel = "notificationId: ${event.notificationId}",
            )
        } catch (e: Exception) {
            log.error("[푸시 발송 실패] notificationId: {}", event.notificationId, e)
        }
    }
}
