package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
class ReportEventListener(
    private val reportRepository: ReportRepository,
    private val notificationService: NotificationService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleReportProgressChangedEvent(event: ReportProgressChangedEvent) {
        val report = reportRepository.findWithParcelAndReporterById(event.reportId)
        if (report == null) {
            log.warn("[알림 발생 실패] 분실 신고를 찾을 수 없습니다. reportId: {}", event.reportId)
            return
        }
        val reporter = report.reporter

        notificationService.create(
            recipient = reporter,
            parcel = report.parcel,
            type = NotificationType.REPORT_PROGRESS_CHANGED,
            title = "분실 신고 처리 상태가 바뀌었습니다",
            message = "[${report.parcel.alias}] 분실 신고가 '${event.progress.description}' 상태가 되었습니다.",
            reportId = report.id,
        )
        log.info("[알림 발생] 수신자: {} | 내용: [{}] 분실 신고가 {} 상태가 되었습니다.", reporter.name, report.parcel.alias, event.progress)
    }
}
