package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime

class ReportEventListenerTest {

    private val student = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val reportRepository: ReportRepository = mock(ReportRepository::class.java)
    private val notificationService: NotificationService = mock(NotificationService::class.java)
    private val listener = ReportEventListener(reportRepository, notificationService)

    @Test
    fun `신고가 아직 이벤트의 상태면 신고자에게 신고 ID를 담은 알림을 만든다`() {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = student)
        val report = Report(id = 7L, parcel = parcel, reporter = student, lostEstimatedAt = LocalDateTime.of(2026, 11, 8, 18, 0), content = "없어요", progress = ReportProgress.IN_PROGRESS)
        `when`(reportRepository.findByIdForUpdate(7L)).thenReturn(report)

        listener.handleReportProgressChangedEvent(ReportProgressChangedEvent(7L, ReportProgress.IN_PROGRESS))

        verify(notificationService).create(
            recipient = student,
            parcel = parcel,
            type = NotificationType.REPORT_PROGRESS_CHANGED,
            title = "분실 신고 처리 상태가 바뀌었습니다",
            message = "[운동화] 분실 신고가 '처리 중' 상태가 되었습니다.",
            unclaimedDays = null,
            reportId = 7L,
        )
    }

    @Test
    fun `알림을 만들기 전에 신고가 더 새 상태로 바뀌었으면 예전 상태 알림은 만들지 않는다`() {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = student)
        val report = Report(id = 7L, parcel = parcel, reporter = student, lostEstimatedAt = LocalDateTime.of(2026, 11, 8, 18, 0), content = "없어요", progress = ReportProgress.DONE)
        `when`(reportRepository.findByIdForUpdate(7L)).thenReturn(report)

        listener.handleReportProgressChangedEvent(ReportProgressChangedEvent(7L, ReportProgress.IN_PROGRESS))

        verifyNoInteractions(notificationService)
    }

    @Test
    fun `알림을 만들기 전에 신고가 지워졌으면 아무것도 하지 않는다`() {
        listener.handleReportProgressChangedEvent(ReportProgressChangedEvent(7L, ReportProgress.DONE))

        verifyNoInteractions(notificationService)
    }
}
