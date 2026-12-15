package com.example.taekbaewatshongserver.domain.chatbot.service

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import java.time.Duration

@ConfigurationProperties(prefix = "chatbot")
data class ChatbotProperties(
    val llm: Llm = Llm(),
    // 학생 한 명이 하루에 LLM 답변을 받을 수 있는 질문 수. 질문 하나에 LLM 요청이 여러 번 나갈 수 있다.
    val dailyLimitPerUser: Int = 10,
    // 서비스 전체가 하루(UTC)에 OpenRouter로 보내는 요청 수. 무료 모델의 공유 한도(하루 약 50회)보다 조금 작게 둔다.
    val dailyGlobalLlmCallLimit: Int = 45,
    val historyWindow: Int = 10,
    val maxLlmCallsPerMessage: Int = 3,
    val maxConcurrentLlmCalls: Int = 20,
    val replyTimeout: Duration = Duration.ofSeconds(25),
    val handoff: Handoff = Handoff(),
) {
    data class Llm(
        // 비어 있으면 LLM을 부르지 않고 담당자 연결 안내로만 동작한다. 앱 기동은 막지 않는다.
        val apiKey: String = "",
        val model: String = "nvidia/nemotron-3.5-super-vl:free",
        val baseUrl: String = "https://openrouter.ai/api/v1",
        val connectTimeout: Duration = Duration.ofSeconds(3),
        val readTimeout: Duration = Duration.ofSeconds(15),
        val temperature: Double = 0.3,
        // 추론 토큰도 여기에 들어간다. 너무 작으면 답이 중간에 잘린다.
        val maxTokens: Int = 2000,
        // 추론 모델은 답하기 전에 생각하는 토큰도 maxTokens에 들어가, 길게 생각하면 답이 비어 버린다. 비우면 보내지 않는다.
        val reasoningEffort: String = "low",
        val rateLimitCooldown: Duration = Duration.ofSeconds(60),
    ) {
        val isConfigured: Boolean
            get() = apiKey.isNotBlank()
    }

    data class Handoff(
        val balanceWindowDays: Long = 30,
    )
}

@Configuration
@EnableConfigurationProperties(ChatbotProperties::class)
class ChatbotPropertiesConfig
