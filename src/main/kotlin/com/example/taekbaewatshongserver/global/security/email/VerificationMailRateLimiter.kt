package com.example.taekbaewatshongserver.global.security.email

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 인증번호 메일 발송 수 제한. 로그인 없이 부를 수 있는 API라, 이메일마다의 제한(DB)만으로는
 * 서로 다른 주소로 메일을 대량 발송하거나 가입 여부를 훑는 것을 막지 못한다.
 *
 * - IP마다 한 시간에 [perIpHourlyLimit]번
 * - 서비스 전체 하루(마지막 초기화부터 24시간)에 [dailyLimit]번. 메일 계정의 하루 발송 한도(Gmail 개인 계정 500통)를 넘지 않게 한다.
 *
 * 메모리 상태라 서버 인스턴스가 하나라고 가정한다([com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotDailyLlmCallBudget]와 같다).
 * IP는 `forward-headers-strategy: framework`로 프록시(Caddy)가 넘긴 클라이언트 주소를 쓴다.
 */
@Component
class VerificationMailRateLimiter internal constructor(
    private val perIpHourlyLimit: Int,
    private val dailyLimit: Int,
    private val clock: Clock,
) {

    @Autowired
    constructor(
        @Value("\${app.mail.verification.per-ip-hourly-limit:30}") perIpHourlyLimit: Int,
        @Value("\${app.mail.verification.daily-limit:300}") dailyLimit: Int,
    ) : this(perIpHourlyLimit, dailyLimit, Clock.systemUTC())

    private val log = LoggerFactory.getLogger(javaClass)
    private val perIp = HashMap<String, Window>()
    private var global = Window(clock.instant(), 0)

    private class Window(val startedAt: Instant, var count: Int)

    /** 한 통을 보낼 자리를 얻는다. 한도를 넘으면 false이고, 이때는 보내지 않는다. */
    @Synchronized
    fun tryAcquire(clientIp: String): Boolean {
        val now = clock.instant()
        if (isOver(global, now, DAY)) global = Window(now, 0)
        if (global.count >= dailyLimit) {
            log.warn("Verification mail daily limit reached: {}", dailyLimit)
            return false
        }

        if (perIp.size >= MAX_TRACKED_IPS) perIp.values.removeIf { isOver(it, now, HOUR) }
        val window = perIp[clientIp]?.takeUnless { isOver(it, now, HOUR) } ?: Window(now, 0).also { perIp[clientIp] = it }
        if (window.count >= perIpHourlyLimit) return false

        window.count += 1
        global.count += 1
        return true
    }

    private fun isOver(window: Window, now: Instant, length: Duration): Boolean = !now.isBefore(window.startedAt.plus(length))

    companion object {
        private val HOUR: Duration = Duration.ofHours(1)
        private val DAY: Duration = Duration.ofDays(1)

        // 지난 IP를 정리하는 기준. 정리해도 남은 IP가 많으면 그대로 두고 계속 센다.
        private const val MAX_TRACKED_IPS = 10_000
    }
}
