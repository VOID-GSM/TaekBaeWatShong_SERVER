package com.example.taekbaewatshongserver.domain.chat.entity

enum class ChatReportReason(val description: String) {
    SPAM("스팸·광고"),
    ABUSE("욕설·비하·괴롭힘"),
    SEXUAL("음란·선정적인 내용"),
    FRAUD("사기·거짓 정보"),
    PERSONAL_INFO("개인정보 노출"),
    OTHER("기타"),
}
