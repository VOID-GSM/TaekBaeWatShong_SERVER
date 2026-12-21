package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.notification.service.PushSender
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

class ChatPushListenerTest {

    private val pushSender: PushSender = mock(PushSender::class.java)
    private val listener = ChatPushListener(pushSender)

    @Test
    fun `받는 사람에게 내용 없이 방 ID를 담아 보낸다`() {
        listener.handleChatMessagePush(ChatMessagePushEvent(recipientId = 2L, roomId = 5L, messageId = 9L))

        verify(pushSender).send(
            2L,
            "새 메시지",
            "새 메시지가 도착했습니다.",
            mapOf("type" to "CHAT_MESSAGE", "roomId" to 5L, "messageId" to 9L),
            "chatMessageId: 9",
        )
    }

    @Test
    fun `푸시 발송이 실패해도 예외를 밖으로 던지지 않는다`() {
        doThrow(RuntimeException("Expo 장애")).`when`(pushSender).send(anyLong(), anyString(), anyString(), anyMap(), anyString())

        listener.handleChatMessagePush(ChatMessagePushEvent(recipientId = 2L, roomId = 5L, messageId = 9L))
    }
}
