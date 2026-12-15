package com.example.taekbaewatshongserver.domain.chatbot.entity

enum class ChatbotSessionStatus {
    ACTIVE, // 챗봇과 대화 중
    HANDED_OFF, // 담당자와 1:1 채팅으로 연결됨 (종료 상태)
    CLOSED, // 같은 학생이 새 상담을 시작해 닫힘 (종료 상태)
}
