package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * LLM 호출 한 번을 주어진 시간 안에서만 기다린다.
 *
 * HTTP 읽기 타임아웃은 데이터가 끊긴 시간만 재므로, 응답이 조금씩 오면 전체 시간을 막지 못한다.
 * 그래서 호출을 가상 스레드에서 돌리고 시간이 지나면 인터럽트한다. 가상 스레드가 소켓을 읽는 중에 인터럽트되면
 * JDK가 소켓을 닫으므로 버려진 호출도 곧 끝난다.
 *
 * 그래도 끝나지 않는 호출이 쌓이지 않도록, 버려진 호출까지 포함해 동시에 [ChatbotProperties.maxConcurrentLlmCalls]개만 돌린다.
 * 자리는 호출한 쪽이 포기한 때가 아니라 스레드가 실제로 끝난 때 돌려준다.
 */
@Component
class BoundedLlmCaller(
    private val llmClient: LlmClient,
    properties: ChatbotProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val permits = Semaphore(properties.maxConcurrentLlmCalls.coerceAtLeast(1), true)

    /** 예외를 던지지 않는다. 자리를 기다리는 시간도 [timeout]에 들어간다. */
    fun complete(request: LlmRequest, timeout: Duration): LlmResult {
        val deadline = System.nanoTime() + timeout.toNanos()
        val task = FutureTask { llmClient.complete(request) }
        var started = false

        return try {
            if (!permits.tryAcquire(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                log.warn("[챗봇] 동시 LLM 호출이 가득 차 대기 시간 초과")
                return LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = false)
            }
            start(task)
            started = true
            task.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (e: TimeoutException) {
            task.cancel(true)
            log.warn("[챗봇] 답변 시간 예산을 넘겨 LLM 호출을 중단")
            LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = true)
        } catch (e: InterruptedException) {
            task.cancel(true)
            Thread.currentThread().interrupt()
            LlmResult.Failure(ChatbotFallbackReason.TIMEOUT, llmCalled = started)
        } catch (e: ExecutionException) {
            // LlmClient는 예외를 던지지 않기로 되어 있지만, 구현이 어기더라도 학생에게 500이 나가지 않게 막는다.
            log.error("[챗봇] LlmClient가 예외를 던짐 | error: {}", e.cause?.javaClass?.simpleName)
            LlmResult.Failure(ChatbotFallbackReason.UPSTREAM_ERROR, llmCalled = true)
        }
    }

    private fun start(task: FutureTask<LlmResult>) {
        Thread.ofVirtual().name("chatbot-llm").start {
            // 시작 전에 취소된 task의 run은 아무것도 하지 않으므로, 자리는 task 안이 아니라 여기서 돌려준다.
            try {
                task.run()
            } finally {
                permits.release()
            }
        }
    }
}
