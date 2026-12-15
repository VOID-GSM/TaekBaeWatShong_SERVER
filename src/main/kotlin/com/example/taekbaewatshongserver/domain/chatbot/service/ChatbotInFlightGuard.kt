package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * 학생 한 명이 처리 중인 질문을 1건으로 제한한다.
 *
 * 하루 한도는 저장된 답변으로 세고 답변은 LLM 호출 뒤에 저장되므로, 동시에 보내면 한도를 넘길 수 있다.
 * 메모리 상태라 서버 인스턴스가 하나라고 가정한다. 여러 대로 늘리면 DB나 공유 저장소의 잠금으로 바꿔야 한다.
 */
@Component
class ChatbotInFlightGuard {
    private val inFlightUserIds = ConcurrentHashMap.newKeySet<Long>()

    /** 이미 처리 중인 질문이 있으면 [ChatbotException.QuestionInProgress]를 던진다. [block]이 어떻게 끝나든 표시를 지운다. */
    fun <T> runExclusively(user: User, block: () -> T): T {
        val userId = requireNotNull(user.id)
        if (!inFlightUserIds.add(userId)) {
            throw ChatbotException.QuestionInProgress()
        }
        return try {
            block()
        } finally {
            inFlightUserIds.remove(userId)
        }
    }
}
