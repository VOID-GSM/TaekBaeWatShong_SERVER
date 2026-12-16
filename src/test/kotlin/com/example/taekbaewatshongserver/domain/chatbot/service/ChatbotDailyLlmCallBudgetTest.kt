package com.example.taekbaewatshongserver.domain.chatbot.service

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatbotDailyLlmCallBudgetTest {

    private class MutableClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId?): Clock = this
    }

    private val clock = MutableClock(Instant.parse("2026-12-15T09:00:00Z"))

    private fun budget(limit: Int) = ChatbotDailyLlmCallBudget(ChatbotProperties(dailyGlobalLlmCallLimit = limit), clock)

    @Test
    fun `기본 한도는 OpenRouter 무료 한도 50회보다 작은 45회다`() {
        val budget = ChatbotDailyLlmCallBudget(ChatbotProperties(), clock)

        repeat(45) { assertTrue(budget.tryAcquire()) }
        assertFalse(budget.tryAcquire())
    }

    @Test
    fun `한도까지만 자리를 주고 그 뒤로는 거절하며 거절은 세지 않는다`() {
        val budget = budget(limit = 3)

        repeat(3) { assertTrue(budget.tryAcquire()) }
        repeat(5) { assertFalse(budget.tryAcquire()) }
        assertEquals(3, budget.usedToday())
    }

    @Test
    fun `UTC 자정에 초기화하고 한국 시각 자정에는 초기화하지 않는다`() {
        val budget = budget(limit = 1)
        assertTrue(budget.tryAcquire())

        // 한국 시각 2026-12-16 00:00 = UTC 2026-12-15 15:00
        clock.now = Instant.parse("2026-12-15T15:00:00Z")
        assertFalse(budget.tryAcquire())

        clock.now = Instant.parse("2026-12-15T23:59:59Z")
        assertFalse(budget.tryAcquire())

        clock.now = Instant.parse("2026-12-16T00:00:00Z")
        assertEquals(0, budget.usedToday())
        assertTrue(budget.tryAcquire())
        assertFalse(budget.tryAcquire())
    }

    @Test
    fun `한도가 0이면 아무 요청도 보내지 않는다`() {
        assertFalse(budget(limit = 0).tryAcquire())
    }
}
