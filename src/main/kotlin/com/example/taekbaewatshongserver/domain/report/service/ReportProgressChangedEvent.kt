package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress

/** 리스너가 알림을 만들 때 신고가 아직 이 상태인지 확인하도록 바뀐 상태를 함께 담는다. */
data class ReportProgressChangedEvent(
    val reportId: Long,
    val progress: ReportProgress,
)
