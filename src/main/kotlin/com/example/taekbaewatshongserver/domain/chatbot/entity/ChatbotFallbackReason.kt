package com.example.taekbaewatshongserver.domain.chatbot.entity

enum class ChatbotFallbackReason {
    NOT_CONFIGURED, // API 키가 없어 LLM을 부르지 않음
    DAILY_LIMIT, // 학생의 하루 질문 한도 초과
    RATE_LIMITED, // LLM 429 또는 429 직후 쿨다운 중
    TIMEOUT, // 연결·읽기 타임아웃 또는 질문 처리 예산 초과
    UPSTREAM_ERROR, // 5xx 등 그 밖의 HTTP 오류
    INVALID_RESPONSE, // 응답 형식 오류
    TOOL_LIMIT, // 최대 호출 횟수 안에 최종 답변이 나오지 않음
}
