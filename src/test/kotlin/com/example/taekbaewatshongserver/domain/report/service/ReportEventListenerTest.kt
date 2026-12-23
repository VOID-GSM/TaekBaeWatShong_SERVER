package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import java.util.Optional

class ReportEventListenerTest {

    private val student = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val reportRepository: ReportRepository = mock(ReportRepository::class.java)
    private val notificationService: NotificationService = mock(NotificationService::class.java)
    private val userRepository: UserRepository = mock(UserRepository::class.java)
    private val listener = ReportEventListener(reportRepository, notificationService, userRepository, AdminBootstrap(VOID_EMAIL))

    private fun staffAdmin(id: Long) = User(id = id, email = "staff$id@gsm.hs.kr", name = "학생부$id", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)

    private fun reportBy(reporter: User): Report {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = reporter)
        return Report(id = 7L, parcel = parcel, reporter = reporter, lostEstimatedAt = LocalDateTime.of(2026, 11, 8, 18, 0), content = "없어요")
    }

    private fun verifyReportCreatedSentTo(recipient: User, report: Report) {
        verify(notificationService).create(
            recipient = recipient,
            parcel = report.parcel,
            type = NotificationType.REPORT_CREATED,
            title = "새 분실 신고가 접수되었습니다",
            message = "[운동화] 새 분실 신고가 접수되었습니다.",
            unclaimedDays = null,
            reportId = 7L,
        )
    }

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

    @Test
    fun `새 분실 신고는 탈퇴하지 않은 학생생활안전부 관리자 모두에게 신고 ID를 담아 알린다`() {
        val report = reportBy(student)
        val staff1 = staffAdmin(10L)
        val staff2 = staffAdmin(11L)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))
        `when`(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)).thenReturn(listOf(staff1, staff2))

        listener.handleReportCreatedEvent(ReportCreatedEvent(7L))

        verify(userRepository).findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)
        verifyReportCreatedSentTo(staff1, report)
        verifyReportCreatedSentTo(staff2, report)
    }

    @Test
    fun `학생생활안전부 관리자가 직접 신고하면 본인에게는 알리지 않고 다른 관리자에게만 알린다`() {
        val reporterStaff = staffAdmin(10L)
        val otherStaff = staffAdmin(11L)
        val report = reportBy(reporterStaff)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))
        `when`(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)).thenReturn(listOf(reporterStaff, otherStaff))

        listener.handleReportCreatedEvent(ReportCreatedEvent(7L))

        verifyReportCreatedSentTo(otherStaff, report)
        verify(notificationService, never()).create(
            recipient = reporterStaff,
            parcel = report.parcel,
            type = NotificationType.REPORT_CREATED,
            title = "새 분실 신고가 접수되었습니다",
            message = "[운동화] 새 분실 신고가 접수되었습니다.",
            unclaimedDays = null,
            reportId = 7L,
        )
    }

    @Test
    fun `VOID 팀 계정은 학생생활안전부가 아니므로 새 분실 신고 알림을 받지 않는다`() {
        val report = reportBy(student)
        val voidTeam = User(id = 9L, email = VOID_EMAIL, name = "VOID", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF)
        val staff = staffAdmin(10L)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))
        `when`(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)).thenReturn(listOf(voidTeam, staff))

        listener.handleReportCreatedEvent(ReportCreatedEvent(7L))

        verifyReportCreatedSentTo(staff, report)
        verify(notificationService, never()).create(
            recipient = voidTeam,
            parcel = report.parcel,
            type = NotificationType.REPORT_CREATED,
            title = "새 분실 신고가 접수되었습니다",
            message = "[운동화] 새 분실 신고가 접수되었습니다.",
            unclaimedDays = null,
            reportId = 7L,
        )
    }

    @Test
    fun `학생생활안전부 관리자가 없으면 새 분실 신고 알림을 만들지 않는다`() {
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportBy(student)))
        `when`(userRepository.findAllByRoleAndAdminTypeAndWithdrawnAtIsNullOrderByIdAsc(Role.ADMIN, AdminType.STAFF)).thenReturn(emptyList())

        listener.handleReportCreatedEvent(ReportCreatedEvent(7L))

        verifyNoInteractions(notificationService)
    }

    @Test
    fun `새 분실 신고 알림을 만들기 전에 신고가 지워졌으면 아무것도 하지 않는다`() {
        `when`(reportRepository.findById(7L)).thenReturn(Optional.empty())

        listener.handleReportCreatedEvent(ReportCreatedEvent(7L))

        verifyNoInteractions(notificationService, userRepository)
    }

    private companion object {
        const val VOID_EMAIL = "teamvoid0107@gmail.com"
    }
}
