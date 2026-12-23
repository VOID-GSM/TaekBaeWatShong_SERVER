package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals

/** 실제 네트워크 호출 없이 MockRestServiceServer로 OpenAI 응답을 흉내 낸다. */
class OpenAiLlmClientTest {

    private class MutableClock(var now: Instant = Instant.parse("2026-12-15T00:00:00Z")) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId?): Clock = this
    }

    private val objectMapper = Jackson2ObjectMapperBuilder.json()
        .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .build<ObjectMapper>()
    private val clock = MutableClock()
    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val endpoint = "https://openai.test/api/v1/chat/completions"

    private fun client(apiKey: String = "test-key", dailyGlobalLimit: Int = 45): OpenAiLlmClient {
        val properties = ChatbotProperties(
            llm = ChatbotProperties.Llm(apiKey = apiKey, model = "gpt-5-mini", baseUrl = "https://openai.test/api/v1/"),
            dailyGlobalLlmCallLimit = dailyGlobalLimit,
        )
        return OpenAiLlmClient(
            properties = properties,
            objectMapper = objectMapper,
            restClient = builder.build(),
            clock = clock,
            dailyLlmCallBudget = ChatbotDailyLlmCallBudget(properties, clock),
        )
    }

    private val request = LlmRequest(
        messages = listOf(
            LlmMessage.System("규칙"),
            LlmMessage.User("내 택배 어디 있어요?"),
            LlmMessage.Assistant(null, listOf(LlmToolCall("call-1", "get_my_parcels", "{}"))),
            LlmMessage.Tool("call-1", """{"count":0}"""),
        ),
        tools = listOf(LlmToolDefinition("get_my_parcels", "내 택배", mapOf("type" to "object"))),
    )

    private fun contentResponse(content: String) = """
        {"id":"gen-1","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"$content"}}]}
    """.trimIndent()

    @Test
    fun `API 키가 없으면 요청을 보내지 않고 NOT_CONFIGURED다`() {
        val result = client(apiKey = "").complete(request)

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.NOT_CONFIGURED, llmCalled = false), result)
        server.verify()
    }

    @Test
    fun `요청은 snake_case 필드와 Bearer 키로 보내고 답변 내용을 돌려준다`() {
        server.expect(requestTo(endpoint))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
            .andExpect(jsonPath("$.model").value("gpt-5-mini"))
            .andExpect(jsonPath("$.tool_choice").value("auto"))
            .andExpect(jsonPath("$.max_completion_tokens").value(2000))
            .andExpect(jsonPath("$.max_tokens").doesNotExist())
            .andExpect(jsonPath("$.reasoning_effort").value("low"))
            .andExpect(jsonPath("$.reasoning").doesNotExist())
            .andExpect(jsonPath("$.temperature").doesNotExist())
            .andExpect(jsonPath("$.tools[0].type").value("function"))
            .andExpect(jsonPath("$.tools[0].function.name").value("get_my_parcels"))
            .andExpect(jsonPath("$.messages[0].role").value("system"))
            .andExpect(jsonPath("$.messages[2].tool_calls[0].id").value("call-1"))
            .andExpect(jsonPath("$.messages[2].tool_calls[0].type").value("function"))
            .andExpect(jsonPath("$.messages[2].tool_calls[0].function.arguments").value("{}"))
            .andExpect(jsonPath("$.messages[2].content").doesNotExist())
            .andExpect(jsonPath("$.messages[3].role").value("tool"))
            .andExpect(jsonPath("$.messages[3].tool_call_id").value("call-1"))
            .andExpect(jsonPath("$.messages[0].toolCalls").doesNotExist())
            .andExpect(jsonPath("$.toolChoice").doesNotExist())
            .andRespond(withSuccess(contentResponse("A 구역에 있어요."), MediaType.APPLICATION_JSON))

        val result = client().complete(request)

        assertEquals(LlmResult.Success("A 구역에 있어요.", emptyList()), result)
        server.verify()
    }

    @Test
    fun `추론 강도를 비우면 reasoning_effort를 보내지 않는다`() {
        val properties = ChatbotProperties(
            llm = ChatbotProperties.Llm(apiKey = "test-key", baseUrl = "https://openai.test/api/v1/", reasoningEffort = ""),
        )
        val noReasoning = OpenAiLlmClient(
            properties = properties,
            objectMapper = objectMapper,
            restClient = builder.build(),
            clock = clock,
            dailyLlmCallBudget = ChatbotDailyLlmCallBudget(properties, clock),
        )
        server.expect(requestTo(endpoint))
            .andExpect(jsonPath("$.reasoning_effort").doesNotExist())
            .andRespond(withSuccess(contentResponse("답"), MediaType.APPLICATION_JSON))

        noReasoning.complete(request)

        server.verify()
    }

    @Test
    fun `temperature를 설정하면 보낸다`() {
        val properties = ChatbotProperties(
            llm = ChatbotProperties.Llm(apiKey = "test-key", baseUrl = "https://openai.test/api/v1/", temperature = 0.3, reasoningEffort = ""),
        )
        val withTemperature = OpenAiLlmClient(
            properties = properties,
            objectMapper = objectMapper,
            restClient = builder.build(),
            clock = clock,
            dailyLlmCallBudget = ChatbotDailyLlmCallBudget(properties, clock),
        )
        server.expect(requestTo(endpoint))
            .andExpect(jsonPath("$.temperature").value(0.3))
            .andRespond(withSuccess(contentResponse("답"), MediaType.APPLICATION_JSON))

        withTemperature.complete(request)

        server.verify()
    }

    @Test
    fun `마지막 호출은 tool_choice none으로 보낸다`() {
        server.expect(requestTo(endpoint))
            .andExpect(jsonPath("$.tool_choice").value("none"))
            .andRespond(withSuccess(contentResponse("답"), MediaType.APPLICATION_JSON))

        client().complete(request.copy(allowToolCalls = false))

        server.verify()
    }

    @Test
    fun `응답의 tool_calls를 도구 호출로 읽는다`() {
        server.expect(requestTo(endpoint)).andRespond(
            withSuccess(
                """
                {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,
                  "tool_calls":[{"id":"call-9","type":"function","function":{"name":"get_my_reports","arguments":"{\"a\":1}"}}]}}]}
                """.trimIndent(),
                MediaType.APPLICATION_JSON,
            ),
        )

        val result = client().complete(request)

        assertEquals(LlmResult.Success(null, listOf(LlmToolCall("call-9", "get_my_reports", """{"a":1}"""))), result)
    }

    @Test
    fun `429를 받으면 Retry-After 동안 요청을 보내지 않는다`() {
        server.expect(ExpectedCount.once(), requestTo(endpoint))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "120"))
        server.expect(ExpectedCount.once(), requestTo(endpoint))
            .andRespond(withSuccess(contentResponse("다시 됨"), MediaType.APPLICATION_JSON))
        val client = client()

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true), client.complete(request))

        clock.now = clock.now.plus(Duration.ofSeconds(119))
        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))

        clock.now = clock.now.plus(Duration.ofSeconds(2))
        assertEquals(LlmResult.Success("다시 됨", emptyList()), client.complete(request))
        server.verify()
    }

    @Test
    fun `Retry-After가 없으면 기본 쿨다운을 쓴다`() {
        server.expect(ExpectedCount.once(), requestTo(endpoint)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))
        val client = client()

        client.complete(request)
        clock.now = clock.now.plus(Duration.ofSeconds(59))

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))
        server.verify()
    }

    @Test
    fun `5xx와 그 밖의 4xx는 재시도 없이 UPSTREAM_ERROR이고 5xx만 다시 부를 수 있다고 표시한다`() {
        mapOf(
            HttpStatus.INTERNAL_SERVER_ERROR to true,
            HttpStatus.BAD_GATEWAY to true,
            HttpStatus.SERVICE_UNAVAILABLE to true,
            HttpStatus.UNAUTHORIZED to false,
            HttpStatus.PAYMENT_REQUIRED to false,
            HttpStatus.NOT_FOUND to false,
        ).forEach { (status, retryable) ->
            server.reset()
            server.expect(ExpectedCount.once(), requestTo(endpoint)).andRespond(withStatus(status))

            assertEquals(LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = retryable), client().complete(request), "$status")
            server.verify()
        }
    }

    @Test
    fun `읽기 타임아웃은 TIMEOUT이다`() {
        server.expect(requestTo(endpoint)).andRespond { throw SocketTimeoutException("Read timed out") }

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true), client().complete(request))
    }

    @Test
    fun `형식이 맞지 않는 응답은 INVALID_RESPONSE다`() {
        val bodies = listOf(
            "not json",
            """{"choices":[]}""",
            """{"error":{"code":400,"message":"bad"}}""",
            """{"choices":[{"message":{"tool_calls":[{"id":"c","function":{}}]}}]}""",
            "",
        )
        bodies.forEach { body ->
            server.reset()
            server.expect(requestTo(endpoint)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON))

            assertEquals(LlmResult.Failure(ChatbotFallbackReason.INVALID_RESPONSE, llmCalled = true), client().complete(request), body)
        }
    }

    @Test
    fun `HTTP 200 본문에 담긴 429도 쿨다운을 시작한다`() {
        listOf("429", "\"429\"").forEach { code ->
            server.reset()
            server.expect(ExpectedCount.once(), requestTo(endpoint))
                .andRespond(withSuccess("""{"error":{"code":$code,"message":"rate limited"}}""", MediaType.APPLICATION_JSON))
            val client = client()

            assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true), client.complete(request))
            assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))
            server.verify()
        }
    }

    @Test
    fun `예상하지 못한 예외도 밖으로 던지지 않는다`() {
        server.expect(requestTo(endpoint)).andRespond { throw IllegalStateException("boom") }

        val result = client().complete(request)

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true), result)
    }

    @Test
    fun `서비스 전체 하루 호출 한도를 다 쓰면 요청을 보내지 않고 RATE_LIMITED다`() {
        server.expect(ExpectedCount.times(2), requestTo(endpoint))
            .andRespond(withSuccess(contentResponse("답"), MediaType.APPLICATION_JSON))
        val client = client(dailyGlobalLimit = 2)

        repeat(2) { assertEquals(LlmResult.Success("답", emptyList()), client.complete(request)) }

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))
        server.verify()
    }

    @Test
    fun `실패한 요청도 하루 호출 한도에 들어간다`() {
        server.expect(ExpectedCount.once(), requestTo(endpoint)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
        server.expect(ExpectedCount.once(), requestTo(endpoint)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS))
        val client = client(dailyGlobalLimit = 2)

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true, retryable = true), client.complete(request))
        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = true), client.complete(request))
        server.verify()

        // 쿨다운이 끝나도 오늘 한도(2회)를 다 썼으므로 보내지 않는다.
        clock.now = clock.now.plus(Duration.ofMinutes(11))
        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))
        server.verify()
    }

    @Test
    fun `쿨다운 중이라 보내지 않은 요청은 하루 호출 한도에 들어가지 않는다`() {
        server.expect(ExpectedCount.once(), requestTo(endpoint))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "30"))
        server.expect(ExpectedCount.once(), requestTo(endpoint))
            .andRespond(withSuccess(contentResponse("답"), MediaType.APPLICATION_JSON))
        val client = client(dailyGlobalLimit = 2)

        client.complete(request)
        repeat(3) { assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request)) }

        clock.now = clock.now.plus(Duration.ofSeconds(31))
        assertEquals(LlmResult.Success("답", emptyList()), client.complete(request))
        assertEquals(LlmResult.Failure(ChatbotFallbackReason.RATE_LIMITED, llmCalled = false), client.complete(request))
        server.verify()
    }
}
