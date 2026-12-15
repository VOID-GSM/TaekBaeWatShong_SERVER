package com.example.taekbaewatshongserver.domain.chatbot.service

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 서비스 전체가 하루에 OpenRouter로 보내는 LLM 요청 수의 상한.
 *
 * OpenRouter 무료 모델의 하루 한도는 계정 하나를 모든 학생이 함께 쓰고, 실패한 요청도 한도에 들어간다.
 * 그래서 실제로 보내는 HTTP 요청(5xx 재시도 포함)마다 하나씩 센다. 한도는 OpenRouter와 같이 UTC 00:00에 초기화한다.
 *
 * 메모리 상태라 서버 인스턴스가 하나라고 가정한다([ChatbotInFlightGuard], 429 쿨다운과 같다).
 * 여러 대로 늘리면 인스턴스마다 따로 세므로 공유 저장소로 옮겨야 한다. 서버를 재시작하면 그날 센 수가 0으로 돌아간다.
 */
@Component
class ChatbotDailyLlmCallBudget internal constructor(
    properties: ChatbotProperties,
    private val clock: Clock,
) {

    @Autowired
    constructor(properties: ChatbotProperties) : this(properties, Clock.systemUTC())

    private val log = LoggerFactory.getLogger(javaClass)
    private val limit = properties.dailyGlobalLlmCallLimit
    private var day: LocalDate = today()
    private var used = 0
    private var exhaustedLogged = false

    /** 요청 하나를 보낼 자리를 얻는다. 오늘 한도를 다 썼으면 false이고, 이때는 요청을 보내지 않는다. */
    @Synchronized
    fun tryAcquire(): Boolean {
        resetIfNewDay()
        if (used >= limit) {
            if (!exhaustedLogged) {
                exhaustedLogged = true
                log.warn("[챗봇 LLM] 서비스 전체의 하루 호출 한도({}회)를 다 써서 UTC 자정까지 호출하지 않습니다.", limit)
            }
            return false
        }
        used++
        return true
    }

    /** 오늘(UTC) 보낸 요청 수 */
    @Synchronized
    fun usedToday(): Int {
        resetIfNewDay()
        return used
    }

    private fun resetIfNewDay() {
        val today = today()
        if (today != day) {
            day = today
            used = 0
            exhaustedLogged = false
        }
    }

    private fun today(): LocalDate = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
}
