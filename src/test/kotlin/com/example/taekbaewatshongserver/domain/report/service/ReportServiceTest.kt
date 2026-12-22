package com.example.taekbaewatshongserver.domain.report.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomCreateResult
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomResponse
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chat.service.ChatService
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportCreateRequest
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportProgressUpdateRequest
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ReportException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.security.access.AccessDeniedException
import java.time.LocalDateTime
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportServiceTest {

    private val student = User(
        id = 1L,
        email = "student@gsm.hs.kr",
        name = "이학생",
        provider = AuthProvider.DATAGSM,
        role = Role.STUDENT,
        studentNumber = "2401",
    )
    private val teacher = User(id = 2L, email = "teacher@gsm.hs.kr", name = "김선생", provider = AuthProvider.DATAGSM, role = Role.TEACHER)
    private val admin = User(id = 10L, email = "admin@gsm.hs.kr", name = "관리자", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)
    private val otherAdmin = User(id = 11L, email = "admin2@gsm.hs.kr", name = "관리자2", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)

    private val reportRepository: ReportRepository = mock(ReportRepository::class.java)
    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val chatService: ChatService = mock(ChatService::class.java)
    private val chatRoomRepository: ChatRoomRepository = mock(ChatRoomRepository::class.java)
    private val eventPublisher: ApplicationEventPublisher = mock(ApplicationEventPublisher::class.java)
    private val service = ReportService(reportRepository, parcelRepository, chatService, chatRoomRepository, eventPublisher, AdminBootstrap(VOID_EMAIL))

    private fun reportOf(reporter: User, chatRoom: ChatRoom? = null) = Report(
        id = 7L,
        parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = reporter),
        reporter = reporter,
        lostEstimatedAt = LocalDateTime.of(2026, 11, 8, 18, 0),
        content = "보관함에 택배가 없습니다.",
        chatRoom = chatRoom,
    )

    private fun roomOf(id: Long, user: User, partner: User) = ChatRoom(
        id = id,
        type = ChatRoomType.STAFF,
        participantLow = ChatRoom.orderPair(user, partner).first,
        participantHigh = ChatRoom.orderPair(user, partner).second,
    )

    private fun roomResponseOf(room: ChatRoom, viewer: User) = ChatRoomResponse.of(room, viewer)

    @Test
    fun `전체 목록은 학번·역할·택배사·신고 내용·채팅방 ID를 채운다`() {
        val room = roomOf(5L, admin, student)
        `when`(reportRepository.findAllByOrderByCreatedAtDesc()).thenReturn(listOf(reportOf(student, room)))

        val summary = service.getAllReports(null).reports.single()

        assertEquals("2401", summary.studentNumber)
        assertEquals(Role.STUDENT, summary.reporterRole)
        assertEquals("CJ대한통운", summary.deliveryCompany)
        assertEquals("보관함에 택배가 없습니다.", summary.content)
        assertEquals(5L, summary.chatRoomId)
    }

    @Test
    fun `선생님 신고는 학번이 null이고 채팅 시작 전에는 채팅방 ID도 null이다`() {
        `when`(reportRepository.findAllByOrderByCreatedAtDesc()).thenReturn(listOf(reportOf(teacher)))

        val summary = service.getAllReports(null).reports.single()

        assertEquals(Role.TEACHER, summary.reporterRole)
        assertNull(summary.studentNumber)
        assertNull(summary.chatRoomId)
    }

    @Test
    fun `상세와 내 신고 목록도 학번과 채팅방 ID를 채운다`() {
        val report = reportOf(student, roomOf(5L, admin, student))
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))
        `when`(reportRepository.findAllByReporterOrderByCreatedAtDesc(student)).thenReturn(listOf(report))

        val detail = service.getReport(admin, 7L)
        assertEquals("2401", detail.studentNumber)
        assertEquals(5L, detail.chatRoomId)

        assertEquals(5L, service.getMyReports(student).reports.single().chatRoomId)
    }

    // Mockito 매처는 null을 돌려주므로, Kotlin의 non-null 인자 검사에 걸리지 않게 실제 값을 대신 돌려준다.
    private fun sameRoom(room: ChatRoom): ChatRoom {
        ArgumentMatchers.same(room)
        return room
    }

    private fun anyTime(): LocalDateTime {
        ArgumentMatchers.any(LocalDateTime::class.java)
        return LocalDateTime.MIN
    }

    private fun givenNewRoom(room: ChatRoom, linkedRows: Int) {
        `when`(chatService.createOrGetRoom(admin, ChatRoomCreateRequest(partnerId = 1L)))
            .thenReturn(ChatRoomCreateResult(roomResponseOf(room, admin), created = true))
        `when`(chatRoomRepository.getReferenceById(room.id)).thenReturn(room)
        `when`(reportRepository.linkChatRoomIfAbsent(ArgumentMatchers.eq(7L), sameRoom(room), anyTime())).thenReturn(linkedRows)
    }

    @Test
    fun `채팅을 시작하면 신고자와의 채팅방을 만들고 비어 있을 때만 신고에 연결한다`() {
        val room = roomOf(5L, admin, student)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(student)))
        givenNewRoom(room, linkedRows = 1)

        val actual = service.startChat(admin, 7L)

        assertTrue(actual.created)
        assertEquals(5L, actual.room.id)
        verify(reportRepository).linkChatRoomIfAbsent(ArgumentMatchers.eq(7L), sameRoom(room), anyTime())
    }

    @Test
    fun `동시에 다른 관리자가 먼저 연결했으면 덮어쓰지 않고 409 예외를 던진다`() {
        val room = roomOf(5L, admin, student)
        `when`(reportRepository.findById(7L))
            .thenReturn(Optional.of(reportOf(student)))
            .thenReturn(Optional.of(reportOf(student, roomOf(6L, otherAdmin, student))))
        givenNewRoom(room, linkedRows = 0)

        assertThrows<ReportException.ChatAlreadyStarted> { service.startChat(admin, 7L) }
    }

    @Test
    fun `동시에 같은 관리자 요청이 먼저 같은 방을 연결했으면 그 방을 반환한다`() {
        val room = roomOf(5L, admin, student)
        `when`(reportRepository.findById(7L))
            .thenReturn(Optional.of(reportOf(student)))
            .thenReturn(Optional.of(reportOf(student, room)))
        givenNewRoom(room, linkedRows = 0)

        assertEquals(5L, service.startChat(admin, 7L).room.id)
    }

    @Test
    fun `이미 이 관리자와 연결된 신고면 연결된 방을 그대로 반환한다`() {
        val room = roomOf(5L, admin, student)
        val report = reportOf(student, room)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))
        `when`(chatService.getRoom(admin, 5L)).thenReturn(roomResponseOf(room, admin))

        val actual = service.startChat(admin, 7L)

        assertFalse(actual.created)
        assertEquals(5L, actual.room.id)
        verify(chatRoomRepository, never()).getReferenceById(anyLong())
    }

    @Test
    fun `다른 관리자가 이미 채팅을 시작한 신고면 409 예외를 던진다`() {
        val report = reportOf(student, roomOf(5L, otherAdmin, student))
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(report))

        assertThrows<ReportException.ChatAlreadyStarted> { service.startChat(admin, 7L) }
    }

    @Test
    fun `존재하지 않는 신고로 채팅을 시작하면 404 예외를 던진다`() {
        `when`(reportRepository.findById(7L)).thenReturn(Optional.empty())

        assertThrows<ReportException.NotFound> { service.startChat(admin, 7L) }
    }

    @Test
    fun `택배기사 관리자는 남의 분실 신고를 조회할 수 없다`() {
        val driver = User(id = 12L, email = "driver@gsm.hs.kr", name = "김택배", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.DRIVER)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(student)))

        assertThrows<AccessDeniedException> { service.getReport(driver, 7L) }
    }

    @Test
    fun `VOID 팀 계정은 학생생활안전부가 아니므로 남의 분실 신고를 조회할 수 없다`() {
        val voidTeam = User(id = 13L, email = VOID_EMAIL, name = "VOID", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(student)))

        assertThrows<AccessDeniedException> { service.getReport(voidTeam, 7L) }
    }

    @Test
    fun `학생생활안전부 관리자는 남의 분실 신고를 조회할 수 있다`() {
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(student)))

        assertEquals(7L, service.getReport(admin, 7L).id)
    }

    @Test
    fun `VOID 팀 계정도 본인이 접수한 분실 신고는 조회할 수 있다`() {
        val voidTeam = User(id = 13L, email = VOID_EMAIL, name = "VOID", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF)
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(voidTeam)))

        assertEquals(7L, service.getReport(voidTeam, 7L).id)
    }

    @Test
    fun `학생은 본인의 분실 신고는 조회하고 남의 신고는 조회할 수 없다`() {
        `when`(reportRepository.findById(7L)).thenReturn(Optional.of(reportOf(student)))

        assertEquals(7L, service.getReport(student, 7L).id)
        assertThrows<AccessDeniedException> { service.getReport(teacher, 7L) }
    }

    @Test
    fun `분실 신고도 공백·하이픈을 지운 운송장 번호로 택배를 찾는다`() {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("123456789012"), alias = "운동화", owner = student)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("123456789012"))).thenReturn(parcel)
        `when`(reportRepository.save(ArgumentMatchers.any(Report::class.java))).thenAnswer { it.getArgument<Report>(0) }

        val response = service.createReport(
            student,
            ReportCreateRequest(" 1234-5678-9012 ", LocalDateTime.of(2026, 11, 8, 18, 0), "보관함에 택배가 없습니다."),
        )

        assertEquals("123456789012", response.invoiceNumber)
    }

    @Test
    fun `분실 신고는 택배 행을 잠가서 찾고, 그 사이 택배가 지워졌으면 409가 아니라 404 예외를 던진다`() {
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("123456789012"))).thenReturn(null)

        assertThrows<ReportException.ParcelNotFound> {
            service.createReport(student, ReportCreateRequest("123456789012", LocalDateTime.of(2026, 11, 8, 18, 0), "보관함에 택배가 없습니다."))
        }
        verify(parcelRepository).findByInvoiceNumberForUpdate(InvoiceNumber.from("123456789012"))
        verify(parcelRepository, never()).findByInvoiceNumber(InvoiceNumber.from("123456789012"))
        verify(reportRepository, never()).save(ArgumentMatchers.any(Report::class.java))
    }

    @Test
    fun `분실 신고를 접수하면 저장된 신고 ID로 접수 알림 이벤트를 발행한다`() {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = student)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("604112345678"))).thenReturn(parcel)
        `when`(reportRepository.save(ArgumentMatchers.any(Report::class.java))).thenAnswer {
            val report = it.getArgument<Report>(0)
            Report(id = 7L, parcel = report.parcel, reporter = report.reporter, lostEstimatedAt = report.lostEstimatedAt, content = report.content)
        }

        service.createReport(student, ReportCreateRequest("604112345678", LocalDateTime.of(2026, 11, 8, 18, 0), "보관함에 택배가 없습니다."))

        verify(eventPublisher).publishEvent(ReportCreatedEvent(7L))
    }

    @Test
    fun `이미 신고된 택배면 접수 알림 이벤트를 발행하지 않는다`() {
        val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = student)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("604112345678"))).thenReturn(parcel)
        `when`(reportRepository.existsByParcel(parcel)).thenReturn(true)

        assertThrows<ReportException.Conflict> {
            service.createReport(student, ReportCreateRequest("604112345678", LocalDateTime.of(2026, 11, 8, 18, 0), "보관함에 택배가 없습니다."))
        }

        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `처리 상태가 바뀌면 새 상태로 알림 이벤트를 발행한다`() {
        val updatedAt = LocalDateTime.of(2026, 11, 9, 9, 0)
        val report = reportOf(student).apply { this.updatedAt = updatedAt }
        `when`(reportRepository.findByIdForUpdate(7L)).thenReturn(report)

        val response = service.updateProgress(7L, ReportProgressUpdateRequest(ReportProgress.IN_PROGRESS))

        assertEquals(ReportProgress.IN_PROGRESS, response.progress)
        assertTrue(report.updatedAt.isAfter(updatedAt))
        verify(eventPublisher).publishEvent(ReportProgressChangedEvent(7L, ReportProgress.IN_PROGRESS))
    }

    @Test
    fun `처리 상태가 그대로면 알림 이벤트를 발행하지 않고 수정 시각도 바꾸지 않는다`() {
        val updatedAt = LocalDateTime.of(2026, 11, 9, 9, 0)
        val report = reportOf(student).apply { this.updatedAt = updatedAt }
        `when`(reportRepository.findByIdForUpdate(7L)).thenReturn(report)

        service.updateProgress(7L, ReportProgressUpdateRequest(ReportProgress.RECEIVED))

        assertEquals(updatedAt, report.updatedAt)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `없는 신고의 처리 상태를 바꾸면 404 예외를 던진다`() {
        assertThrows<ReportException.NotFound> { service.updateProgress(7L, ReportProgressUpdateRequest(ReportProgress.DONE)) }

        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `공백·하이픈만 있는 운송장 번호로 분실 신고하면 택배를 찾기 전에 400 예외를 던진다`() {
        listOf("", "   ", "-", " - ").forEach {
            val e = assertThrows<ReportException.InvalidInvoice> {
                service.createReport(student, ReportCreateRequest(it, LocalDateTime.of(2026, 11, 8, 18, 0), "보관함에 택배가 없습니다."))
            }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
            assertEquals(HttpStatus.BAD_REQUEST, e.status)
        }

        verifyNoInteractions(parcelRepository, reportRepository)
    }

    private companion object {
        const val VOID_EMAIL = "teamvoid0107@gmail.com"
    }
}
