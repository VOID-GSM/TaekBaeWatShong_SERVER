package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 외부 호출 없이 이 PC의 로컬 HTTP 서버만 부른다. 실제 소켓이어야 타임아웃과 중단 동작을 확인할 수 있다. */
class BoundedLlmCallerTest {

    private val serverExecutor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = serverExecutor
        start()
    }
    private val request = LlmRequest(listOf(LlmMessage.User("질문")), emptyList())

    @AfterEach
    fun tearDown() {
        server.stop(0)
        serverExecutor.shutdownNow()
    }

    private fun properties(readTimeout: Duration = Duration.ofSeconds(15), maxConcurrent: Int = 20) = ChatbotProperties(
        llm = ChatbotProperties.Llm(apiKey = "test", baseUrl = "http://127.0.0.1:${server.address.port}", readTimeout = readTimeout),
        maxConcurrentLlmCalls = maxConcurrent,
    )

    private fun client(properties: ChatbotProperties) = OpenRouterLlmClient(
        properties,
        Jackson2ObjectMapperBuilder.json().build<ObjectMapper>(),
        ChatbotDailyLlmCallBudget(properties),
    )

    private fun respond(handler: (HttpExchange) -> Unit) {
        server.createContext("/chat/completions") { exchange ->
            exchange.requestBody.readBytes()
            handler(exchange)
        }
    }

    @Test
    fun `응답이 조금씩 와도 예산에서 끊고 버려진 호출의 연결을 닫는다`() {
        val disconnected = CountDownLatch(1)
        respond { exchange ->
            exchange.sendResponseHeaders(200, 0)
            try {
                // 읽기 타임아웃(15초)에는 걸리지 않는 속도로 20초 동안 보낸다.
                repeat(200) {
                    exchange.responseBody.write("\n".toByteArray())
                    exchange.responseBody.flush()
                    Thread.sleep(100)
                }
            } catch (e: IOException) {
                disconnected.countDown()
            }
        }
        val properties = properties(maxConcurrent = 1)
        val caller = BoundedLlmCaller(client(properties), properties)

        val startedAt = System.nanoTime()
        val result = caller.complete(request, Duration.ofSeconds(1))
        val elapsedMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis()

        assertEquals(LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true), result)
        assertTrue(elapsedMs in 900..4000, "예산 1초인데 ${elapsedMs}ms 걸렸다")
        assertTrue(disconnected.await(5, TimeUnit.SECONDS), "버려진 호출이 연결을 닫지 않았다")
    }

    @Test
    fun `헤더나 본문을 기다리다 난 읽기 타임아웃은 TIMEOUT이다`() {
        val properties = properties(readTimeout = Duration.ofMillis(300))
        val release = CountDownLatch(1)
        val requests = AtomicInteger()
        respond { exchange ->
            if (requests.incrementAndGet() == 2) {
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.write("{".toByteArray())
                exchange.responseBody.flush()
            }
            release.await(10, TimeUnit.SECONDS)
            exchange.close()
        }

        repeat(2) {
            assertEquals(LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true), client(properties).complete(request), "요청 ${it + 1}")
        }
        release.countDown()
    }

    @Test
    fun `중단되지 않는 호출이 남아도 동시 호출 수를 넘기지 않고 끝나면 자리를 돌려준다`() {
        val release = CountDownLatch(1)
        val started = AtomicInteger()
        val stubborn = object : LlmClient {
            override fun complete(request: LlmRequest): LlmResult {
                started.incrementAndGet()
                while (release.count > 0) {
                    try {
                        release.await()
                    } catch (e: InterruptedException) {
                        continue
                    }
                }
                return LlmResult.Success("답", emptyList())
            }
        }
        val caller = BoundedLlmCaller(stubborn, ChatbotProperties(maxConcurrentLlmCalls = 2))

        val results = (1..5).map { caller.complete(request, Duration.ofMillis(200)) as LlmResult.Failure }

        assertTrue(results.all { it.reason == ChatbotFallbackReason.TIMEOUT })
        assertEquals(listOf(true, true, false, false, false), results.map { it.llmCalled })
        assertEquals(2, started.get())

        release.countDown()
        assertEquals(LlmResult.Success("답", emptyList()), caller.complete(request, Duration.ofSeconds(5)))
    }
}
