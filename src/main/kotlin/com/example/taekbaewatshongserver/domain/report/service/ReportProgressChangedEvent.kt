package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress

/** 빠르게 두 번 바뀌어도 알림마다 그때 바뀐 상태를 쓰도록 새 상태를 함께 담는다. */
data class ReportProgressChangedEvent(
    val reportId: Long,
    val progress: ReportProgress,
)
