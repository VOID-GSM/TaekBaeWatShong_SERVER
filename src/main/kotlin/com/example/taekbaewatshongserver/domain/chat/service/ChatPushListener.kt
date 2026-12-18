package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.notification.service.PushSender
import com.example.taekbaewatshongserver.global.config.TaskExecutionConfig
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 새 채팅 메시지를 받는 사람에게 푸시로 알린다. 알림 목록에는 저장하지 않는다.
 *
 * - 잠금 화면에 보이므로 보낸 사람과 내용은 넣지 않는다.
 * - 서버는 사용자가 어떤 방을 보고 있는지 모르므로 항상 보내고, 앱이 `data.roomId`를 보고 열려 있는 방의 푸시를 숨긴다.
 * - 메시지가 커밋된 뒤 푸시 전용 실행기에서 보내므로, 푸시가 실패하거나 느려도 메시지 전송에는 영향이 없다.
 */
@Component
class ChatPushListener(
    private val pushSender: PushSender,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async(TaskExecutionConfig.PUSH_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleChatMessagePush(event: ChatMessagePushEvent) {
        try {
            pushSender.send(
                recipientId = event.recipientId,
                title = TITLE,
                body = BODY,
                data = mapOf(
                    "type" to TYPE,
                    "roomId" to event.roomId,
                    "messageId" to event.messageId,
                ),
                logLabel = "chatMessageId: ${event.messageId}",
            )
        } catch (e: Exception) {
            log.error("[채팅 푸시 발송 실패] chatMessageId: {}", event.messageId, e)
        }
    }

    companion object {
        const val TYPE = "CHAT_MESSAGE"
        private const val TITLE = "새 메시지"
        private const val BODY = "새 메시지가 도착했습니다."
    }
}
