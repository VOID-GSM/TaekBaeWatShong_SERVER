package com.example.taekbaewatshongserver.global.security.email

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerificationMailRateLimiterTest {

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }

    private val clock = MutableClock(Instant.parse("2026-12-24T00:00:00Z"))

    @Test
    fun `IP마다 한 시간 한도를 넘으면 막고 한 시간이 지나면 다시 연다`() {
        val limiter = VerificationMailRateLimiter(perIpHourlyLimit = 2, dailyLimit = 100, clock = clock)

        assertTrue(limiter.tryAcquire("1.1.1.1"))
        assertTrue(limiter.tryAcquire("1.1.1.1"))
        assertFalse(limiter.tryAcquire("1.1.1.1"))
        assertTrue(limiter.tryAcquire("2.2.2.2"))

        clock.now = clock.now.plus(Duration.ofHours(1))
        assertTrue(limiter.tryAcquire("1.1.1.1"))
    }

    @Test
    fun `서비스 전체 하루 한도는 IP가 달라도 함께 센다`() {
        val limiter = VerificationMailRateLimiter(perIpHourlyLimit = 100, dailyLimit = 3, clock = clock)

        assertTrue(limiter.tryAcquire("1.1.1.1"))
        assertTrue(limiter.tryAcquire("2.2.2.2"))
        assertTrue(limiter.tryAcquire("3.3.3.3"))
        assertFalse(limiter.tryAcquire("4.4.4.4"))

        clock.now = clock.now.plus(Duration.ofDays(1))
        assertTrue(limiter.tryAcquire("4.4.4.4"))
    }

    @Test
    fun `IP 한도에 막힌 요청은 전체 한도를 쓰지 않는다`() {
        val limiter = VerificationMailRateLimiter(perIpHourlyLimit = 1, dailyLimit = 2, clock = clock)

        assertTrue(limiter.tryAcquire("1.1.1.1"))
        repeat(5) { assertFalse(limiter.tryAcquire("1.1.1.1")) }
        assertTrue(limiter.tryAcquire("2.2.2.2"))
    }
}
