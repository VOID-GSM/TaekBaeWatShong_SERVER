package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotMessageSendRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotActiveSessionResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotMessageListResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotReplyResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotSessionResponse
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotSessionStore.ReplyOutcome
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotSessionStore.TurnPreparation
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotToolExecutor.HandoffProposal
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * 챗봇 상담 오케스트레이터.
 *
 * 컨벤션과 달리 클래스 레벨 @Transactional을 달지 않는다. readOnly 트랜잭션도 시작할 때 DB 커넥션을 잡으므로,
 * LLM 응답을 기다리는 동안(최대 수십 초) 커넥션을 쥐지 않도록 DB 작업은 [ChatbotSessionStore]의 짧은 트랜잭션으로만 한다.
 * 이 구조는 `spring.jpa.open-in-view: false`일 때만 효과가 있다. 켜져 있으면 요청이 끝날 때까지 커넥션을 쥔다.
 * LLM 쪽 실패는 예외로 내보내지 않고 모두 대체 답변(fallbackReason)으로 저장한다.
 * 일시적인 서버 오류(5xx)는 질문 하나에 한 번만, 남은 예산이 충분할 때 다시 부른다. 무료 모델은 실패한 호출도 하루 한도에 들어가기 때문이다.
 */
@Service
class ChatbotService(
    private val chatbotSessionStore: ChatbotSessionStore,
    private val boundedLlmCaller: BoundedLlmCaller,
    private val chatbotToolExecutor: ChatbotToolExecutor,
    private val chatbotInFlightGuard: ChatbotInFlightGuard,
    private val properties: ChatbotProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun createSession(user: User): ChatbotSessionResponse = chatbotSessionStore.createSession(user)

    fun getActiveSession(user: User): ChatbotActiveSessionResponse = chatbotSessionStore.getActive(user)

    fun getMessages(user: User, sessionId: Long): ChatbotMessageListResponse = chatbotSessionStore.getMessages(user, sessionId)

    fun sendMessage(user: User, sessionId: Long, request: ChatbotMessageSendRequest): ChatbotReplyResponse = chatbotInFlightGuard.runExclusively(user) {
        answer(user, sessionId, request)
    }

    private fun answer(user: User, sessionId: Long, request: ChatbotMessageSendRequest): ChatbotReplyResponse {
        val ready = when (val preparation = chatbotSessionStore.prepareTurn(user, sessionId, request.content.trim())) {
            is TurnPreparation.Completed -> return preparation.response
            is TurnPreparation.Ready -> preparation
        }

        val outcome = converse(user, ready)
        return chatbotSessionStore.saveReply(ready, outcome)
    }

    private fun converse(user: User, ready: TurnPreparation.Ready): ReplyOutcome {
        val messages = mutableListOf<LlmMessage>(LlmMessage.System(ChatbotPrompt.SYSTEM))
        ready.history.forEach {
            messages += when (it.role) {
                ChatbotMessageRole.USER -> LlmMessage.User(it.content)
                ChatbotMessageRole.ASSISTANT -> LlmMessage.Assistant(it.content)
            }
        }

        val deadline = System.nanoTime() + properties.replyTimeout.toNanos()
        val maxCalls = properties.maxLlmCallsPerMessage.coerceAtLeast(1)
        var llmCalled = false
        var handoff: HandoffProposal? = null
        var retried = false

        // 대체 답변은 항상 연결을 권한다. 이 질문에서 request_handoff가 이미 기록됐으면 그 대상·요약을 유지하고, 아니면 둘 다 null이다.
        fun fallback(reason: ChatbotFallbackReason): ReplyOutcome {
            log.warn("[챗봇] 대체 답변 | sessionId: {} | reason: {}", ready.sessionId, reason)
            return ReplyOutcome(
                content = ChatbotSessionStore.FALLBACK_MESSAGE,
                llmCalled = llmCalled,
                fallbackReason = reason,
                handoffSuggested = true,
                handoffTarget = handoff?.target,
                handoffSummary = handoff?.summary,
            )
        }

        for (call in 1..maxCalls) {
            val remaining = Duration.ofNanos(deadline - System.nanoTime())
            if (!remaining.isPositive) {
                return fallback(ChatbotFallbackReason.TIMEOUT)
            }
            val isLastCall = call == maxCalls
            val request = LlmRequest(messages = messages.toList(), tools = chatbotToolExecutor.definitions, allowToolCalls = !isLastCall)
            var result = boundedLlmCaller.complete(request, timeout = remaining)
            if (result is LlmResult.Failure && result.retryable && !retried) {
                val left = Duration.ofNanos(deadline - System.nanoTime())
                if (left > MIN_RETRY_BUDGET) {
                    retried = true
                    llmCalled = llmCalled || result.llmCalled
                    log.info("[챗봇] 일시적 오류로 한 번 더 호출 | sessionId: {}", ready.sessionId)
                    result = boundedLlmCaller.complete(request, timeout = left)
                }
            }

            when (result) {
                is LlmResult.Failure -> {
                    llmCalled = llmCalled || result.llmCalled
                    return fallback(result.reason)
                }
                is LlmResult.Success -> {
                    llmCalled = true
                    if (result.toolCalls.isEmpty()) {
                        val content = result.content?.trim()?.takeIf { it.isNotEmpty() }
                            ?: return fallback(ChatbotFallbackReason.INVALID_RESPONSE)
                        return ReplyOutcome(
                            content = content,
                            llmCalled = true,
                            handoffSuggested = handoff != null,
                            handoffTarget = handoff?.target,
                            handoffSummary = handoff?.summary,
                        )
                    }
                    if (isLastCall) {
                        return fallback(ChatbotFallbackReason.TOOL_LIMIT)
                    }
                    messages += LlmMessage.Assistant(result.content, result.toolCalls)
                    result.toolCalls.forEach { toolCall ->
                        val execution = chatbotToolExecutor.execute(user, toolCall)
                        execution.handoff?.let { handoff = it }
                        messages += LlmMessage.Tool(toolCallId = toolCall.id, content = execution.resultJson)
                    }
                }
            }
        }
        return fallback(ChatbotFallbackReason.TOOL_LIMIT)
    }

    companion object {
        // 다시 불러도 답을 받기 어려운 짧은 시간은 쓰지 않고 바로 대체 답변을 준다.
        private val MIN_RETRY_BUDGET: Duration = Duration.ofSeconds(3)
    }
}
