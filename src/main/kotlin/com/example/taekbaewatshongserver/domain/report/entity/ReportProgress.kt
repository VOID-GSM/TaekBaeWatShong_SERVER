package com.example.taekbaewatshongserver.domain.report.entity

enum class ReportProgress(val description: String) {
    RECEIVED("접수"),
    IN_PROGRESS("처리 중"),
    DONE("완료"),
}
