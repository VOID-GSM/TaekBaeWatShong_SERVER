package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * OpenRouter Chat Completions 클라이언트.
 * https://openrouter.ai/docs/api-reference/chat-completion
 *
 * 무료 모델의 하루 호출 한도는 서비스 전체가 함께 쓰므로 여기서는 재시도하지 않는다. 5xx만 retryable로 표시하고, 다시 부를지는 [ChatbotService]가 정한다.
 * 429를 받으면 쿨다운 동안 요청을 보내지 않는다 (메모리 상태라 서버 인스턴스마다 따로 센다).
 * 실제로 요청을 보내기 직전에 [ChatbotDailyLlmCallBudget]에서 자리를 얻고, 서비스 전체의 하루 한도를 다 썼으면 보내지 않고 RATE_LIMITED다.
 * 요청·응답 본문은 학생 질문과 택배 정보가 들어 있어 로그에 남기지 않는다.
 */
@Component
class OpenRouterLlmClient internal constructor(
    private val properties: ChatbotProperties,
    private val objectMapper: ObjectMapper,
    private val restClient: RestClient,
    private val clock: Clock,
    private val dailyLlmCallBudget: ChatbotDailyLlmCallBudget,
) : LlmClient {

    @Autowired
    constructor(properties: ChatbotProperties, objectMapper: ObjectMapper, dailyLlmCallBudget: ChatbotDailyLlmCallBudget) : this(
        properties = properties,
        objectMapper = objectMapper,
        restClient = defaultRestClient(properties.llm),
        clock = Clock.systemUTC(),
        dailyLlmCallBudget = dailyLlmCallBudget,
    )

    private val log = LoggerFactory.getLogger(javaClass)
    private val llm = properties.llm
    private val cooldownUntil = AtomicReference(Instant.EPOCH)

    init {
        if (!llm.isConfigured) {
            log.warn("[챗봇] OPENROUTER_API_KEY가 없어 챗봇이 담당자 연결 안내로만 동작합니다.")
        }
    }

    override fun complete(request: LlmRequest): LlmResult {
        if (!llm.isConfigured) {
            return LlmResult.Failure(ChatbotFallbackReason.NOT_CONFIGURED, llmCalled = false)
        }
        if (clock.instant().isBefore(cooldownUntil.get())) {
            return LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false)
        }
        if (!dailyLlmCallBudget.tryAcquire()) {
            return LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false)
        }

        val startedAt = System.nanoTime()
        val result = try {
            send(request)
        } catch (e: RestClientResponseException) {
            handleHttpError(e)
        } catch (e: ResourceAccessException) {
            LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true)
        } catch (e: RuntimeException) {
            // 헤더나 본문을 읽다가 난 타임아웃은 ResourceAccessException이 아니라 RestClientException으로 감싸여 온다.
            if (isTimeout(e)) {
                LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true)
            } else {
                log.error("[챗봇 LLM] 예상하지 못한 오류 | model: {} | error: {}", llm.model, e.javaClass.simpleName)
                LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true)
            }
        }

        val elapsedMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis()
        when (result) {
            is LlmResult.Success -> log.info("[챗봇 LLM] 성공 | model: {} | {}ms | toolCalls: {}", llm.model, elapsedMs, result.toolCalls.size)
            is LlmResult.Failure -> log.warn("[챗봇 LLM] 실패 | model: {} | {}ms | reason: {}", llm.model, elapsedMs, result.reason)
        }
        return result
    }

    private fun send(request: LlmRequest): LlmResult {
        val body = objectMapper.writeValueAsString(toWire(request))
        val responseBody = restClient.post()
            .uri("${llm.baseUrl.trimEnd('/')}/chat/completions")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${llm.apiKey}")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .body(String::class.java)

        return parse(responseBody)
    }

    private fun isTimeout(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(MAX_CAUSE_DEPTH).any { it is SocketTimeoutException }

    private fun handleHttpError(e: RestClientResponseException): LlmResult.Failure {
        val status = e.statusCode.value()
        log.warn("[챗봇 LLM] HTTP 오류 | model: {} | status: {}", llm.model, status)
        if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            startCooldown(e.responseHeaders?.getFirst(HttpHeaders.RETRY_AFTER))
            return LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true)
        }
        return LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = e.statusCode.is5xxServerError)
    }

    private fun startCooldown(retryAfter: String?) {
        val requested = retryAfter?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { Duration.ofSeconds(it) }
            ?: llm.rateLimitCooldown
        val cooldown = requested.coerceAtMost(MAX_COOLDOWN)
        cooldownUntil.set(clock.instant().plus(cooldown))
        log.warn("[챗봇 LLM] 429 쿨다운 시작 | {}초", cooldown.seconds)
    }

    private fun parse(responseBody: String?): LlmResult {
        if (responseBody.isNullOrBlank()) {
            return invalid()
        }
        val response = try {
            objectMapper.readValue(responseBody, OpenRouterChatResponse::class.java)
        } catch (e: Exception) {
            return invalid()
        }
        if (response.error != null) {
            // OpenRouter는 HTTP 200 본문에 오류를 담아 보내기도 한다.
            if (response.error["code"]?.toString() == HttpStatus.TOO_MANY_REQUESTS.value().toString()) {
                startCooldown(retryAfter = null)
                return LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true)
            }
            return invalid()
        }
        val message = response.choices?.firstOrNull()?.message ?: return invalid()

        val toolCalls = message.toolCalls.orEmpty().map { call ->
            val id = call.id?.takeIf { it.isNotBlank() } ?: return invalid()
            val function = call.function ?: return invalid()
            val name = function.name?.takeIf { it.isNotBlank() } ?: return invalid()
            LlmToolCall(id = id, name = name, argumentsJson = function.arguments?.takeIf { it.isNotBlank() } ?: "{}")
        }
        return LlmResult.Success(content = message.content?.takeIf { it.isNotBlank() }, toolCalls = toolCalls)
    }

    private fun invalid() = LlmResult.Failure(ChatbotFallbackReason.INVALID_RESPONSE, llmCalled = true)

    private fun toWire(request: LlmRequest): OpenRouterChatRequest = OpenRouterChatRequest(
        model = llm.model,
        messages = request.messages.map { it.toWire() },
        tools = request.tools.takeIf { it.isNotEmpty() }?.map {
            OpenRouterTool(function = OpenRouterFunctionDefinition(it.name, it.description, it.parametersJsonSchema))
        },
        toolChoice = when {
            request.tools.isEmpty() -> null
            request.allowToolCalls -> "auto"
            else -> "none"
        },
        temperature = llm.temperature,
        maxTokens = llm.maxTokens,
        // 생각한 내용은 쓰지 않으므로 응답에서 뺀다.
        reasoning = llm.reasoningEffort.takeIf { it.isNotBlank() }?.let { mapOf("effort" to it, "exclude" to true) },
    )

    private fun LlmMessage.toWire(): OpenRouterMessage = when (this) {
        is LlmMessage.System -> OpenRouterMessage(role = "system", content = content)
        is LlmMessage.User -> OpenRouterMessage(role = "user", content = content)
        is LlmMessage.Assistant -> OpenRouterMessage(
            role = "assistant",
            content = content,
            toolCalls = toolCalls.takeIf { it.isNotEmpty() }?.map {
                OpenRouterToolCall(id = it.id, function = OpenRouterFunctionCall(it.name, it.argumentsJson))
            },
        )
        is LlmMessage.Tool -> OpenRouterMessage(role = "tool", content = content, toolCallId = toolCallId)
    }

    companion object {
        private const val MAX_CAUSE_DEPTH = 10
        private val MAX_COOLDOWN: Duration = Duration.ofMinutes(10)

        private fun defaultRestClient(llm: ChatbotProperties.Llm): RestClient = RestClient.builder()
            .requestFactory(
                SimpleClientHttpRequestFactory().apply {
                    setConnectTimeout(llm.connectTimeout)
                    setReadTimeout(llm.readTimeout)
                },
            )
            .build()
    }
}

// 이 프로젝트에는 Jackson naming strategy가 없으므로 snake_case 필드는 반드시 @JsonProperty로 이름을 지정한다.

@JsonInclude(JsonInclude.Include.NON_NULL)
data class OpenRouterChatRequest(
    val model: String,
    val messages: List<OpenRouterMessage>,
    val tools: List<OpenRouterTool>? = null,
    @JsonProperty("tool_choice")
    val toolChoice: String? = null,
    val temperature: Double? = null,
    @JsonProperty("max_tokens")
    val maxTokens: Int? = null,
    val reasoning: Map<String, Any>? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class OpenRouterMessage(
    val role: String,
    val content: String? = null,
    @JsonProperty("tool_calls")
    val toolCalls: List<OpenRouterToolCall>? = null,
    @JsonProperty("tool_call_id")
    val toolCallId: String? = null,
)

data class OpenRouterTool(
    val type: String = "function",
    val function: OpenRouterFunctionDefinition,
)

data class OpenRouterFunctionDefinition(
    val name: String,
    val description: String,
    val parameters: Map<String, Any>,
)

data class OpenRouterToolCall(
    val id: String,
    val type: String = "function",
    val function: OpenRouterFunctionCall,
)

data class OpenRouterFunctionCall(
    val name: String,
    val arguments: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class OpenRouterChatResponse(
    val choices: List<Choice>? = null,
    val error: Map<String, Any?>? = null,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Choice(
        val message: ResponseMessage? = null,
        @JsonProperty("finish_reason")
        val finishReason: String? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ResponseMessage(
        val content: String? = null,
        @JsonProperty("tool_calls")
        val toolCalls: List<ResponseToolCall>? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ResponseToolCall(
        val id: String? = null,
        val function: ResponseFunction? = null,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class ResponseFunction(
        val name: String? = null,
        val arguments: String? = null,
    )
}
