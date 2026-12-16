package com.example.taekbaewatshongserver.domain.chat.entity

enum class ChatRoomType {
    STAFF, // 학생생활안전부 관리자(ADMIN + STAFF) ↔ 학생/선생님
    CLIENT, // 학생 ↔ 선생님 (DataGSM 로그인 전용)
    COUNCIL, // 학생 ↔ 학생회 학생 (챗봇 연계로만 생성)
}
