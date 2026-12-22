package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomCreateResult
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chat.service.ChatService
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportCreateRequest
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportProgressUpdateRequest
import com.example.taekbaewatshongserver.domain.report.dto.response.*
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ReportException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional(readOnly = true)
class ReportService(
    private val reportRepository: ReportRepository,
    private val parcelRepository: ParcelRepository,
    private val chatService: ChatService,
    private val chatRoomRepository: ChatRoomRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val adminBootstrap: AdminBootstrap,
) {

    @Transactional
    fun createReport(user: User, request: ReportCreateRequest): ReportCreateResponse {
        val invoiceNumber = InvoiceNumber.fromOrNull(request.invoiceNumber)
            ?: throw ReportException.InvalidInvoice()

        // 택배 삭제(ParcelEditService.deleteParcel)도 이 행을 잠그므로, 동시에 들어오면 하나씩 처리된다.
        // 삭제가 먼저면 택배가 없어 404, 신고가 먼저면 삭제가 "분실 신고가 접수된 택배" 409가 된다.
        // 잠그지 않으면 지워진 택배를 가리키는 INSERT가 외래 키에 걸려 "이미 분실 신고된 택배"(409)로 잘못 안내된다.
        val parcel = parcelRepository.findByInvoiceNumberForUpdate(invoiceNumber)
            ?: throw ReportException.ParcelNotFound()

        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인이 등록한 택배만 분실 신고할 수 있습니다.")
        }

        if (reportRepository.existsByParcel(parcel)) {
            throw ReportException.Conflict()
        }

        val report = Report(
            parcel = parcel,
            reporter = user,
            lostEstimatedAt = request.lostEstimatedAt,
            content = request.content,
        )

        return try {
            val savedReport = reportRepository.save(report)
            eventPublisher.publishEvent(ReportCreatedEvent(savedReport.id))
            ReportCreateResponse.from(savedReport)
        } catch (e: DataIntegrityViolationException) {
            throw ReportException.Conflict()
        }
    }

    fun getMyReports(user: User): MyReportListResponse {
        val reports = reportRepository.findAllByReporterOrderByCreatedAtDesc(user)
        return MyReportListResponse(reports.map { MyReportListResponse.MyReportDetail.from(it) })
    }

    fun getReport(user: User, reportId: Long): ReportDetailResponse {
        val report = reportRepository.findById(reportId)
            .orElseThrow { ReportException.NotFound() }

        // VOID 팀 계정도 STAFF지만 학생생활안전부가 아니므로 ADMIN_STAFF 권한과 같은 기준으로 남의 신고를 막는다.
        val isStudentAffairs = user.isStaffAdmin && !adminBootstrap.isVoidTeam(user)
        if (!isStudentAffairs && report.reporter.id != user.id) {
            throw AccessDeniedException("본인의 분실 신고만 조회할 수 있습니다.")
        }

        return ReportDetailResponse.from(report)
    }

    fun getAllReports(progress: ReportProgress?): ReportListResponse {
        val reports = if (progress != null) {
            reportRepository.findAllByProgressOrderByCreatedAtDesc(progress)
        } else {
            reportRepository.findAllByOrderByCreatedAtDesc()
        }

        return ReportListResponse(reports.map { ReportListResponse.ReportSummary.from(it) })
    }

    @Transactional
    fun updateProgress(reportId: Long, request: ReportProgressUpdateRequest): ReportProgressResponse {
        // 관리자 두 명이 동시에 같은 상태로 바꿔도 한 요청만 '바뀜'으로 판단해 알림이 한 번만 가도록 잠근다.
        val report = reportRepository.findByIdForUpdate(reportId)
            ?: throw ReportException.NotFound()

        if (report.updateProgress(request.progress)) {
            eventPublisher.publishEvent(ReportProgressChangedEvent(report.id, report.progress))
        }

        return ReportProgressResponse.from(report)
    }

    // ChatService.createOrGetRoom이 이 트랜잭션에 합류하므로, 동시 생성 경합 후 재조회를 위해 같은 격리 수준을 쓴다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun startChat(admin: User, reportId: Long): ChatRoomCreateResult {
        val report = reportRepository.findById(reportId)
            .orElseThrow { ReportException.NotFound() }

        report.chatRoom?.let { linkedRoom ->
            if (!linkedRoom.contains(admin)) {
                throw ReportException.ChatAlreadyStarted()
            }
            return ChatRoomCreateResult(chatService.getRoom(admin, linkedRoom.id), created = false)
        }

        val reporterId = requireNotNull(report.reporter.id)
        val result = chatService.createOrGetRoom(admin, ChatRoomCreateRequest(partnerId = reporterId))
        val linked = reportRepository.linkChatRoomIfAbsent(reportId, chatRoomRepository.getReferenceById(result.room.id), LocalDateTime.now())

        if (linked == 0) {
            val linkedRoomId = reportRepository.findById(reportId)
                .orElseThrow { ReportException.NotFound() }
                .chatRoom?.id
            if (linkedRoomId != result.room.id) {
                throw ReportException.ChatAlreadyStarted()
            }
        }

        return result
    }
}
