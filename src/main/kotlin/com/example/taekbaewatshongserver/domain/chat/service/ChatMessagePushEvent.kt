package com.example.taekbaewatshongserver.domain.chat.service

/** 메시지가 저장(커밋)된 뒤 받는 사람에게 푸시를 보내기 위한 이벤트. 비동기 리스너가 DB를 읽지 않도록 필요한 값만 담는다. */
data class ChatMessagePushEvent(
    val recipientId: Long,
    val roomId: Long,
    val messageId: Long,
)
