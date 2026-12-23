package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
class ReportEventListener(
    private val reportRepository: ReportRepository,
    private val notificationService: NotificationService,
    private val userRepository: UserRepository,
    private val adminBootstrap: AdminBootstrap,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 상태를 빠르게 연달아 바꾸면 이벤트가 병렬로 처리되므로, 신고를 잠근 채 지금 상태가 이벤트의 상태와 같을 때만 알림을 만든다.
     * 이미 더 새 상태로 바뀌었으면 그 변경의 이벤트가 알림을 만들므로 건너뛴다. 상태 변경도 같은 행을 잠그므로
     * 알림은 상태가 바뀐 순서대로 만들어지고, 알림 목록의 최신 항목이 실제 신고 상태와 어긋나지 않는다.
     */
    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleReportProgressChangedEvent(event: ReportProgressChangedEvent) {
        val report = reportRepository.findByIdForUpdate(event.reportId)
        if (report == null) {
            log.warn("[알림 발생 실패] 분실 신고를 찾을 수 없습니다. reportId: {}", event.reportId)
            return
        }
        if (report.progress != event.progress) {
            log.info("[알림 건너뜀] 분실 신고가 이미 다른 상태로 바뀌었습니다. reportId: {} | 이벤트: {} | 현재: {}", report.id, event.progress, report.progress)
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

    /**
     * 새 분실 신고를 탈퇴하지 않은 학생생활안전부 관리자 모두에게 알린다. 택배기사·키오스크 계정은 adminType이 달라 빠진다.
     * VOID 팀 계정도 STAFF지만 학생생활안전부가 아니어서 신고를 조회할 수 없으므로 뺀다.
     * 신고자가 학생생활안전부 관리자 본인이면 자기 신고 알림은 받지 않는다.
     */
    @Async
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handleReportCreatedEvent(event: ReportCreatedEvent) {
        val report = reportRepository.findById(event.reportId).orElse(null)
        if (report == null) {
            log.warn("[알림 발생 실패] 분실 신고를 찾을 수 없습니다. reportId: {}", event.reportId)
            return
        }
        val reporterId = report.reporter.id
        val recipients = userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)
            .filterNot(adminBootstrap::isVoidTeam)
            .filter { it.id != reporterId }

        recipients.forEach { admin ->
            notificationService.create(
                recipient = admin,
                parcel = report.parcel,
                type = NotificationType.REPORT_CREATED,
                title = "새 분실 신고가 접수되었습니다",
                message = "[${report.parcel.alias}] 새 분실 신고가 접수되었습니다.",
                reportId = report.id,
            )
        }
        log.info("[알림 발생] 새 분실 신고 reportId: {} | 수신자 {}명", report.id, recipients.size)
    }
}
