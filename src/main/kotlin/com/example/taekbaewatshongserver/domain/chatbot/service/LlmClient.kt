package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason

/** OpenAI Chat Completions 호환 LLM 호출. 구현은 [OpenRouterLlmClient] 하나다. */
interface LlmClient {
    /** 절대 예외를 던지지 않는다. 모든 실패는 [LlmResult.Failure]로 돌려준다. */
    fun complete(request: LlmRequest): LlmResult
}

data class LlmRequest(
    val messages: List<LlmMessage>,
    val tools: List<LlmToolDefinition>,
    // false면 tool_choice = "none"으로 보내 도구 없이 답변하게 한다 (마지막 호출)
    val allowToolCalls: Boolean = true,
)

sealed interface LlmMessage {
    data class System(val content: String) : LlmMessage
    data class User(val content: String) : LlmMessage
    data class Assistant(val content: String?, val toolCalls: List<LlmToolCall> = emptyList()) : LlmMessage
    data class Tool(val toolCallId: String, val content: String) : LlmMessage
}

data class LlmToolCall(val id: String, val name: String, val argumentsJson: String)

data class LlmToolDefinition(val name: String, val description: String, val parametersJsonSchema: Map<String, Any>)

sealed interface LlmResult {
    data class Success(val content: String?, val toolCalls: List<LlmToolCall>) : LlmResult

    /** [reason]에는 NOT_CONFIGURED, RATE_LIMITED, TIMEOUT, UPSTREAM_ERROR, INVALID_RESPONSE만 온다. */
    /** [retryable]은 일시적인 서버 오류(5xx)일 때만 true다. 한도 초과·설정 오류는 다시 불러도 같으므로 false다. */
    data class Failure(val reason: ChatbotFallbackReason, val llmCalled: Boolean, val retryable: Boolean = false) : LlmResult
}
