package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelBulkCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelClaimRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelKioskScanRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelRegisterRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelZoneAssignRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelBulkCompleteResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelKioskScanResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelClaimQr
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.security.access.AccessDeniedException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import java.time.LocalDateTime
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParcelServiceTest {

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val parcelClaimQrRepository: ParcelClaimQrRepository = mock(ParcelClaimQrRepository::class.java)
    private val trackingService: SmartTaekbaeTrackingService = mock(SmartTaekbaeTrackingService::class.java)
    private val eventPublisher: ApplicationEventPublisher = mock(ApplicationEventPublisher::class.java)
    private val transactionManager: PlatformTransactionManager = mock(PlatformTransactionManager::class.java).also {
        `when`(it.getTransaction(any())).thenReturn(SimpleTransactionStatus())
    }
    private val service = ParcelService(
        parcelRepository,
        parcelClaimQrRepository,
        trackingService,
        eventPublisher,
        transactionManager,
    )
    private val objectMapper = Jackson2ObjectMapperBuilder.json().build<ObjectMapper>()

    private fun parcel(id: Long, status: ParcelStatus, arrivedAt: LocalDateTime? = null, claimedAt: LocalDateTime? = null) = Parcel(
        id = id,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from("INV$id"),
        alias = "운동화",
        owner = owner,
        zone = Zone.A,
        status = status,
        arrivedAt = arrivedAt,
        claimedAt = claimedAt,
    )

    private fun json(value: Any): JsonNode = objectMapper.valueToTree(value)

    @Test
    fun `PENDING·ARRIVED 조회는 전체를 읽지 않고 상태로 조회한다`() {
        listOf(ParcelStatus.PENDING, ParcelStatus.ARRIVED).forEach { status ->
            `when`(parcelRepository.findAllByStatusOrderByCreatedAtDesc(status)).thenReturn(listOf(parcel(1L, status)))

            assertEquals(listOf(status), service.getAllParcels(status).parcels.map { it.status })
        }

        verify(parcelRepository, never()).findAllExcludingClaimedBefore(
            claimed = any() ?: ParcelStatus.CLAIMED,
            claimedAfter = any() ?: LocalDateTime.MIN,
        )
    }

    @Test
    fun `상태를 생략하면 3일이 지난 수령 택배를 DB 조회에서 뺀다`() {
        val now = LocalDateTime.now()
        val rows = listOf(
            parcel(1L, ParcelStatus.PENDING),
            parcel(2L, ParcelStatus.ARRIVED, now.minusDays(5)),
            parcel(3L, ParcelStatus.CLAIMED, now.minusDays(5), now.minusDays(2)),
        )
        val captor = ArgumentCaptor.forClass(LocalDateTime::class.java)
        `when`(
            parcelRepository.findAllExcludingClaimedBefore(
                claimed = eq(ParcelStatus.CLAIMED) ?: ParcelStatus.CLAIMED,
                claimedAfter = captor.capture() ?: LocalDateTime.MIN,
            ),
        ).thenReturn(rows)

        val before = LocalDateTime.now()
        val ids = service.getAllParcels(null).parcels.map { it.id }
        val after = LocalDateTime.now()

        assertEquals(listOf(1L, 2L, 3L), ids)
        assertTrue(captor.value in before.minusDays(3)..after.minusDays(3))
    }

    @Test
    fun `내 택배를 상태 없이 조회하면 3일이 지난 수령 택배를 DB 조회에서 뺀다`() {
        val now = LocalDateTime.now()
        val captor = ArgumentCaptor.forClass(LocalDateTime::class.java)
        `when`(
            parcelRepository.findAllByOwnerExcludingClaimedBefore(
                owner = eq(owner) ?: owner,
                claimed = eq(ParcelStatus.CLAIMED) ?: ParcelStatus.CLAIMED,
                claimedAfter = captor.capture() ?: LocalDateTime.MIN,
            ),
        ).thenReturn(
            listOf(
                parcel(1L, ParcelStatus.ARRIVED, now.minusDays(1)),
                parcel(2L, ParcelStatus.CLAIMED, now.minusDays(5), now.minusDays(2)),
            ),
        )

        val before = LocalDateTime.now()
        val ids = service.getMyParcels(owner, null).parcels.map { it.id }
        val after = LocalDateTime.now()

        assertEquals(listOf(1L, 2L), ids)
        assertTrue(captor.value in before.minusDays(3)..after.minusDays(3))
    }

    @Test
    fun `내 택배를 PENDING·ARRIVED로 조회하면 상태로 조회한다`() {
        listOf(ParcelStatus.PENDING, ParcelStatus.ARRIVED).forEach { status ->
            `when`(parcelRepository.findAllByOwnerAndStatusOrderByCreatedAtDesc(owner, status))
                .thenReturn(listOf(parcel(1L, status)))

            assertEquals(listOf(status), service.getMyParcels(owner, status).parcels.map { it.status })
        }

        verify(parcelRepository, never()).findAllByOwnerExcludingClaimedBefore(
            owner = any() ?: owner,
            claimed = any() ?: ParcelStatus.CLAIMED,
            claimedAfter = any() ?: LocalDateTime.MIN,
        )
    }

    @Test
    fun `내 택배 JSON에 서버 기준 방치 값이 실린다`() {
        val now = LocalDateTime.now()
        `when`(
            parcelRepository.findAllByOwnerExcludingClaimedBefore(
                owner = eq(owner) ?: owner,
                claimed = eq(ParcelStatus.CLAIMED) ?: ParcelStatus.CLAIMED,
                claimedAfter = any() ?: LocalDateTime.MIN,
            ),
        ).thenReturn(
            listOf(
                parcel(1L, ParcelStatus.ARRIVED, now.minusHours(25)),
                parcel(2L, ParcelStatus.ARRIVED, now.minusHours(23)),
                parcel(3L, ParcelStatus.PENDING),
            ),
        )

        val (overdue, stored, pending) = json(service.getMyParcels(owner, null))["parcels"].toList()

        assertTrue(overdue["isOverdue"].isBoolean && overdue["isOverdue"].booleanValue())
        assertTrue(overdue["elapsedSeconds"].longValue() in 90_000L..90_060L)
        assertFalse(overdue.has("overdue"))
        assertFalse(stored["isOverdue"].booleanValue())
        assertTrue(pending["elapsedSeconds"].isNull)
        assertFalse(pending["isOverdue"].booleanValue())
    }

    @Test
    fun `구역별 조회 JSON에도 서버 기준 방치 값이 실린다`() {
        `when`(parcelRepository.findAllByStatusOrderByCreatedAtDesc(ParcelStatus.ARRIVED))
            .thenReturn(listOf(parcel(1L, ParcelStatus.ARRIVED, LocalDateTime.now().minusHours(25))))

        val detail = json(service.getParcelsByZone(Zone.A))["zones"][0]["parcels"][0]

        assertTrue(detail["isOverdue"].booleanValue())
        assertTrue(detail["elapsedSeconds"].longValue() >= 90_000L)
    }

    @Test
    fun `방치 순위는 24시간 전을 기준 시각으로 조회한다`() {
        val before = LocalDateTime.now()
        service.getUnclaimedRanking()
        val after = LocalDateTime.now()

        val captor = ArgumentCaptor.forClass(LocalDateTime::class.java)
        verify(parcelRepository).findTop3ByStatusAndArrivedAtLessThanEqualOrderByArrivedAtAscIdAsc(
            status = eq(ParcelStatus.ARRIVED) ?: ParcelStatus.ARRIVED,
            arrivedAt = captor.capture() ?: LocalDateTime.MIN,
        )
        assertTrue(captor.value in before.minusHours(24)..after.minusHours(24))
    }

    @Test
    fun `카메라로 읽은 운송장 번호에 공백이나 하이픈이 있어도 수령 처리한다`() {
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)

        val response = service.claimParcel(owner, ParcelClaimRequest(" IN-V1\n"))

        assertEquals("CLAIMED", response.status)
        assertEquals(ParcelStatus.CLAIMED, arrived.status)
        assertEquals(owner, arrived.claimedBy)
    }

    @Test
    fun `다른 사람의 택배는 바코드를 찍어도 수령 처리하지 않는다`() {
        val other = User(id = 2L, email = "other@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)

        assertThrows<AccessDeniedException> { service.claimParcel(other, ParcelClaimRequest("INV1")) }
        assertEquals(ParcelStatus.ARRIVED, arrived.status)
    }

    @Test
    fun `등록할 때도 운송장 번호의 공백과 하이픈을 지우고 저장한다`() {
        `when`(trackingService.track("CJ대한통운", "123456789012")).thenReturn(TrackingResult.Found(null))
        `when`(parcelRepository.save(any(Parcel::class.java))).thenAnswer { it.getArgument<Parcel>(0) }

        val response = service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "1234-5678 9012"))

        assertEquals("123456789012", response.invoiceNumber)
        verify(parcelRepository).existsByInvoiceNumber(InvoiceNumber.from("123456789012"))
    }

    @Test
    fun `하이픈만 있는 운송장 번호는 외부 검증 전에 거부하고 저장하지 않는다`() {
        assertThrows<ParcelException.InvalidInvoice> { service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "- -")) }

        verify(trackingService, never()).track(anyString(), anyString())
        verifyNoInteractions(parcelRepository)
    }

    @Test
    fun `하이픈만 찍힌 바코드로 수령하면 404가 아니라 400 예외를 던진다`() {
        assertThrows<ParcelException.InvalidInvoice> { service.claimParcel(owner, ParcelClaimRequest("-")) }

        verifyNoInteractions(parcelRepository)
    }

    @Test
    fun `공백·하이픈만 있는 운송장 번호로 도착 처리하면 조회 전에 400 예외를 던진다`() {
        listOf("", "   ", "-", " - ").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { service.completeParcelScan(ParcelCompleteRequest(it, Zone.A)) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }

        verifyNoInteractions(parcelRepository, eventPublisher)
    }

    @Test
    fun `공백·하이픈만 있는 운송장 번호로 키오스크 스캔하면 조회 전에 400 예외를 던진다`() {
        listOf("", "   ", "-", " - ").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { service.scanAtKiosk(ParcelKioskScanRequest(it, Zone.A, "qr-token")) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }

        verifyNoInteractions(parcelRepository, parcelClaimQrRepository, eventPublisher)
    }

    @Test
    fun `도착 처리할 택배가 없으면 정규화한 값이 아니라 보낸 값 그대로 404 메시지에 넣는다`() {
        val e = assertThrows<ParcelException.NotFound> { service.completeParcelScan(ParcelCompleteRequest("6041-1234 5678")) }

        assertEquals("해당 운송장 번호의 택배를 찾을 수 없습니다. (6041-1234 5678)", e.message)
        verify(parcelRepository).findByInvoiceNumberForUpdate(InvoiceNumber.from("604112345678"))
    }

    @Test
    fun `키오스크에서 등록되지 않은 택배를 스캔하면 보낸 값 그대로 404 메시지에 넣는다`() {
        val e = assertThrows<ParcelException.NotFound> { service.scanAtKiosk(ParcelKioskScanRequest("6041-1234 5678")) }

        assertEquals("해당 운송장 번호의 택배를 찾을 수 없습니다. (6041-1234 5678)", e.message)
        verify(parcelRepository).findByInvoiceNumberForUpdate(InvoiceNumber.from("604112345678"))
    }

    @Test
    fun `키오스크에서 도착 전 택배를 스캔하면 구역을 배정해 도착 처리하고 도착 이벤트를 발행한다`() {
        val pending = parcel(1L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(pending)

        val response = service.scanAtKiosk(ParcelKioskScanRequest(" IN-V1\n", Zone.C))

        assertEquals(ParcelKioskScanResponse.Action.ARRIVED, response.action)
        assertEquals(ParcelStatus.ARRIVED, response.parcel.status)
        assertEquals(Zone.C, response.parcel.zone)
        assertNotNull(pending.arrivedAt)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `키오스크에서 보관 중인 택배와 수령 QR을 스캔하면 가져간 사람을 기록하고 수령 이벤트를 발행한다`() {
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)

        val friend = User(id = 2L, email = "friend@gsm.hs.kr", name = "김친구", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        arrived.delegate = friend
        `when`(parcelClaimQrRepository.findByQrToken("qr-friend"))
            .thenReturn(ParcelClaimQr(user = friend, qrToken = "qr-friend", expiresAt = LocalDateTime.now().plusMinutes(1)))

        `when`(parcelClaimQrRepository.consume("qr-friend")).thenReturn(1)

        val response = service.scanAtKiosk(ParcelKioskScanRequest("INV1", Zone.C, " qr-friend\n"))

        assertEquals(friend, arrived.claimedBy)
        assertEquals("김친구", response.parcel.claimedByName)
        assertEquals("이학생", response.parcel.ownerName)
        assertEquals(ParcelKioskScanResponse.Action.CLAIMED, response.action)
        assertEquals(ParcelStatus.CLAIMED, response.parcel.status)
        assertEquals(Zone.A, response.parcel.zone)
        assertNotNull(arrived.claimedAt)
        verify(eventPublisher).publishEvent(ParcelClaimedEvent(1L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `수령 QR 없이 보관 중인 택배를 스캔하면 바꾸지 않고 QR을 요청한다`() {
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)

        listOf(null, "", " ").forEach { token ->
            val response = service.scanAtKiosk(ParcelKioskScanRequest("INV1", Zone.C, token))

            assertEquals(ParcelKioskScanResponse.Action.CLAIMER_REQUIRED, response.action)
            assertEquals(ParcelStatus.ARRIVED, response.parcel.status)
            assertEquals(Zone.A, arrived.zone)
        }
        verifyNoInteractions(eventPublisher, parcelClaimQrRepository)
    }

    @Test
    fun `자동 도착한 택배의 키오스크 첫 스캔은 도착과 구역을 기록하고 다음 스캔부터 QR을 요청한다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(parcel)

        val first = service.scanAtKiosk(ParcelKioskScanRequest("INV1", Zone.C))
        val second = service.scanAtKiosk(ParcelKioskScanRequest("INV1", Zone.D))

        assertEquals(ParcelKioskScanResponse.Action.ARRIVED, first.action)
        assertEquals(ParcelKioskScanResponse.Action.CLAIMER_REQUIRED, second.action)
        assertEquals(Zone.C, parcel.zone)
        assertFalse(parcel.isAwaitingScan)
        verify(eventPublisher).publishEvent(ParcelZoneAssignedEvent(1L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `자동 도착한 뒤 스캔하지 않은 택배도 주인의 QR이 있으면 바로 수령한다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(parcel)
        `when`(parcelClaimQrRepository.findByQrToken("qr-owner"))
            .thenReturn(ParcelClaimQr(user = owner, qrToken = "qr-owner", expiresAt = LocalDateTime.now().plusMinutes(1)))

        `when`(parcelClaimQrRepository.consume("qr-owner")).thenReturn(1)

        val response = service.scanAtKiosk(ParcelKioskScanRequest("INV1", claimerQrToken = "qr-owner"))

        assertEquals(ParcelKioskScanResponse.Action.CLAIMED, response.action)
        assertEquals(owner, parcel.claimedBy)
        verify(eventPublisher).publishEvent(ParcelClaimedEvent(1L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `대리 수령인으로 지정되지 않은 사람의 QR이나 만료된 QR로는 수령할 수 없다`() {
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        val stranger = User(id = 3L, email = "stranger@gsm.hs.kr", name = "박학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)
        `when`(parcelClaimQrRepository.findByQrToken("qr-stranger"))
            .thenReturn(ParcelClaimQr(user = stranger, qrToken = "qr-stranger", expiresAt = LocalDateTime.now().plusMinutes(1)))
        `when`(parcelClaimQrRepository.findByQrToken("qr-expired"))
            .thenReturn(ParcelClaimQr(user = owner, qrToken = "qr-expired", expiresAt = LocalDateTime.now().minusSeconds(1)))

        assertThrows<ParcelException.ClaimerNotAllowed> { service.scanAtKiosk(ParcelKioskScanRequest("INV1", claimerQrToken = "qr-stranger")) }
        assertThrows<ParcelException.InvalidClaimQr> { service.scanAtKiosk(ParcelKioskScanRequest("INV1", claimerQrToken = "qr-expired")) }

        assertEquals(ParcelStatus.ARRIVED, arrived.status)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `모르는 수령 QR이거나 도착 전 택배에 수령 QR을 찍으면 상태를 바꾸지 않는다`() {
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        val pending = parcel(2L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(arrived)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV2"))).thenReturn(pending)

        assertThrows<ParcelException.InvalidClaimQr> { service.scanAtKiosk(ParcelKioskScanRequest("INV1", claimerQrToken = "unknown")) }
        assertThrows<ParcelException.InvalidStatus> { service.scanAtKiosk(ParcelKioskScanRequest("INV2", claimerQrToken = "unknown")) }

        assertEquals(ParcelStatus.ARRIVED, arrived.status)
        assertEquals(ParcelStatus.PENDING, pending.status)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `키오스크에서 이미 수령한 택배나 등록되지 않은 택배를 스캔하면 이벤트 없이 예외를 던진다`() {
        val now = LocalDateTime.now()
        val claimed = parcel(1L, ParcelStatus.CLAIMED, now.minusHours(2), now.minusHours(1))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(claimed)

        assertThrows<ParcelException.InvalidStatus> { service.scanAtKiosk(ParcelKioskScanRequest("INV1")) }
        assertThrows<ParcelException.NotFound> { service.scanAtKiosk(ParcelKioskScanRequest("INV2")) }
        assertThrows<ParcelException.InvalidInvoice> { service.scanAtKiosk(ParcelKioskScanRequest("-")) }

        assertEquals(now.minusHours(1), claimed.claimedAt)
        verifyNoInteractions(eventPublisher)
    }

    private fun register(result: TrackingResult) = run {
        `when`(trackingService.track("CJ대한통운", "123456789012")).thenReturn(result)
        `when`(parcelRepository.save(any(Parcel::class.java))).thenAnswer { it.getArgument<Parcel>(0) }
        service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "123456789012"))
    }

    @Test
    fun `등록은 중복 확인 트랜잭션을 닫은 뒤 외부 배송 조회를 하고 새 트랜잭션에서 저장한다`() {
        register(TrackingResult.Found(DeliveryStage.IN_TRANSIT))

        val order = inOrder(trackingService, transactionManager, parcelRepository, eventPublisher)
        order.verify(transactionManager).getTransaction(argThat { it?.isReadOnly == true })
        order.verify(parcelRepository).existsByInvoiceNumber(InvoiceNumber.from("123456789012"))
        order.verify(transactionManager).commit(any())
        order.verify(trackingService).track("CJ대한통운", "123456789012")
        order.verify(transactionManager).getTransaction(argThat { it?.isReadOnly == false })
        order.verify(parcelRepository).save(any(Parcel::class.java))
        order.verify(eventPublisher).publishEvent(ParcelRegisteredEvent(0L))
        order.verify(transactionManager).commit(any())
    }

    @Test
    fun `중복 확인 뒤 같은 운송장이 먼저 저장되면 409로 거부하고 알리지 않는다`() {
        `when`(trackingService.track("CJ대한통운", "123456789012")).thenReturn(TrackingResult.Found(null))
        `when`(parcelRepository.save(any(Parcel::class.java))).thenThrow(DataIntegrityViolationException("uk_parcels_invoice_number"))

        val exception = assertThrows<ParcelException.Conflict> {
            service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "123456789012"))
        }

        assertEquals("이미 등록된 운송장 번호입니다.", exception.message)
        verify(transactionManager).rollback(any())
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `등록할 때 조회된 배송 단계를 함께 저장한다`() {
        val response = register(TrackingResult.Found(DeliveryStage.IN_TRANSIT))

        assertEquals(ParcelStatus.PENDING, response.status)
        assertEquals(DeliveryStage.IN_TRANSIT, response.deliveryStage)
        assertNull(response.arrivedAt)
        verify(eventPublisher).publishEvent(ParcelRegisteredEvent(0L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `이미 배송 완료된 택배는 자동 배송 조회와 같은 스캔 대기 상태로 등록하고 도착을 알린다`() {
        val saved = ArgumentCaptor.forClass(Parcel::class.java)

        val response = register(TrackingResult.Found(DeliveryStage.DELIVERED))

        verify(parcelRepository).save(saved.capture())
        val registered = saved.value
        val synced = parcel(2L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        assertEquals(synced.status, registered.status)
        assertEquals(synced.arrivalSource, registered.arrivalSource)
        assertEquals(synced.deliveryStage, registered.deliveryStage)
        assertTrue(registered.isAwaitingScan)
        assertNotNull(registered.arrivedAt)
        assertNull(registered.zone)

        assertEquals(ParcelStatus.ARRIVED, response.status)
        assertEquals(DeliveryStage.DELIVERED, response.deliveryStage)
        assertEquals(registered.arrivedAt, response.arrivedAt)

        val events = inOrder(eventPublisher)
        events.verify(eventPublisher).publishEvent(ParcelRegisteredEvent(0L))
        events.verify(eventPublisher).publishEvent(ParcelArrivedEvent(0L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `배송 완료로 등록한 택배의 첫 스캔은 도착 시각을 두고 구역만 기록한다`() {
        val saved = ArgumentCaptor.forClass(Parcel::class.java)
        register(TrackingResult.Found(DeliveryStage.DELIVERED))
        verify(parcelRepository).save(saved.capture())
        val registered = saved.value
        val arrivedAt = registered.arrivedAt
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("123456789012"))).thenReturn(registered)

        val response = service.completeParcelScan(ParcelCompleteRequest("123456789012", Zone.B))

        assertEquals(ParcelStatus.ARRIVED, response.status)
        assertEquals(Zone.B, response.zone)
        assertEquals(arrivedAt, registered.arrivedAt)
        assertFalse(registered.isAwaitingScan)
        verify(eventPublisher).publishEvent(ParcelZoneAssignedEvent(0L))
        verify(eventPublisher, times(1)).publishEvent(ParcelArrivedEvent(0L))
    }

    @Test
    fun `배송 완료로 등록한 택배를 키오스크에서 스캔하면 수령이 아니라 도착으로 처리한다`() {
        val saved = ArgumentCaptor.forClass(Parcel::class.java)
        register(TrackingResult.Found(DeliveryStage.DELIVERED))
        verify(parcelRepository).save(saved.capture())
        val registered = saved.value
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("123456789012"))).thenReturn(registered)

        val response = service.scanAtKiosk(ParcelKioskScanRequest("123456789012", zone = Zone.C))

        assertEquals(ParcelKioskScanResponse.Action.ARRIVED, response.action)
        assertEquals(Zone.C, registered.zone)
        assertFalse(registered.isAwaitingScan)
        verify(eventPublisher, times(1)).publishEvent(ParcelArrivedEvent(0L))
    }

    @Test
    fun `이미 등록된 운송장은 배송 완료여도 외부 조회 없이 409로 거부한다`() {
        `when`(parcelRepository.existsByInvoiceNumber(InvoiceNumber.from("123456789012"))).thenReturn(true)

        val exception = assertThrows<ParcelException.Conflict> { register(TrackingResult.Found(DeliveryStage.DELIVERED)) }

        assertEquals("이미 등록된 운송장 번호입니다.", exception.message)
        verify(trackingService, never()).track(anyString(), anyString())
        verify(parcelRepository, never()).save(any(Parcel::class.java))
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `잘못된 운송장은 거부하고 조회할 수 없는 운송장은 등록한다`() {
        assertThrows<ParcelException.InvalidInvoice> { register(TrackingResult.InvalidInvoice) }
        assertEquals(ParcelStatus.PENDING, register(TrackingResult.Unavailable(affectsAll = true)).status)
    }

    @Test
    fun `택배사가 배송 중이어도 스캔하면 완료로 응답한다`() {
        val pending = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.IN_TRANSIT) }
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(pending)

        val response = service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.B))

        assertEquals(ParcelStatus.ARRIVED, response.status)
        assertEquals(DeliveryStage.DELIVERED, response.deliveryStage)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
    }

    @Test
    fun `배송 완료가 조회되면 도착 알림을 보내고 이후 스캔은 구역 배정만 알린다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(parcel)

        service.applyDeliveryStage(1L, DeliveryStage.DELIVERED)
        service.applyDeliveryStage(1L, DeliveryStage.DELIVERED)
        val response = service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.B))

        assertEquals(Zone.B, response.zone)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
        verify(eventPublisher).publishEvent(ParcelZoneAssignedEvent(1L))
        assertThrows<ParcelException.InvalidStatus> { service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.C)) }
    }

    @Test
    fun `자동 도착 후 이미 배정된 구역으로 스캔하면 구역 배정을 다시 알리지 않는다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(parcel)

        service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.A))

        assertFalse(parcel.isAwaitingScan)
        verify(eventPublisher, never()).publishEvent(ParcelZoneAssignedEvent(1L))
    }

    @Test
    fun `도착한 택배를 다른 구역으로 옮기면 구역 배정을 한 번 알린다`() {
        val parcel = parcel(1L, ParcelStatus.ARRIVED, LocalDateTime.now())
        `when`(parcelRepository.findById(1L)).thenReturn(Optional.of(parcel))

        val response = service.assignZone(1L, ParcelZoneAssignRequest(Zone.B))

        assertEquals(Zone.B, response.zone)
        assertEquals(Zone.B, parcel.zone)
        verify(eventPublisher, times(1)).publishEvent(ParcelZoneAssignedEvent(1L))
        verifyNoMoreInteractions(eventPublisher)
    }

    @Test
    fun `도착한 택배를 같은 구역으로 다시 배정하면 알리지 않는다`() {
        val parcel = parcel(1L, ParcelStatus.ARRIVED, LocalDateTime.now())
        `when`(parcelRepository.findById(1L)).thenReturn(Optional.of(parcel))

        val response = service.assignZone(1L, ParcelZoneAssignRequest(Zone.A))

        assertEquals(Zone.A, response.zone)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `도착 전 택배는 구역이 바뀌어도 알리지 않는다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING)
        `when`(parcelRepository.findById(1L)).thenReturn(Optional.of(parcel))

        val response = service.assignZone(1L, ParcelZoneAssignRequest(Zone.B))

        assertEquals(Zone.B, response.zone)
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `없는 택배에 구역을 배정하면 NotFound를 던진다`() {
        `when`(parcelRepository.findById(99L)).thenReturn(Optional.empty())

        assertThrows<ParcelException.NotFound> { service.assignZone(99L, ParcelZoneAssignRequest(Zone.B)) }
        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `일괄 도착 처리는 실패한 운송장을 건너뛰고 나머지를 단건과 같은 규칙으로 처리한다`() {
        val pending = parcel(1L, ParcelStatus.PENDING)
        val carrierArrived = parcel(2L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        val arrivedAt = carrierArrived.arrivedAt
        val claimed = parcel(3L, ParcelStatus.CLAIMED)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(pending)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV2"))).thenReturn(carrierArrived)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV3"))).thenReturn(claimed)

        val response = service.completeParcelScans(
            ParcelBulkCompleteRequest(listOf("INV3", "INV-1", "INV1", "INV2", "NONE", " - "), Zone.B),
        )

        assertEquals(listOf(1L, 2L), response.arrived.map { it.id })
        assertEquals(
            mapOf(
                " - " to ParcelBulkCompleteResponse.Reason.INVALID_INVOICE,
                "INV3" to ParcelBulkCompleteResponse.Reason.INVALID_STATUS,
                "NONE" to ParcelBulkCompleteResponse.Reason.NOT_FOUND,
            ),
            response.failed.associate { it.invoiceNumber to it.reason },
        )
        assertEquals(ParcelStatus.ARRIVED, pending.status)
        assertEquals(Zone.B, pending.zone)
        assertFalse(carrierArrived.isAwaitingScan)
        assertEquals(arrivedAt, carrierArrived.arrivedAt)
        assertEquals(ParcelStatus.CLAIMED, claimed.status)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
        verify(eventPublisher).publishEvent(ParcelZoneAssignedEvent(2L))
        verify(eventPublisher, never()).publishEvent(ParcelArrivedEvent(2L))
        verify(eventPublisher, never()).publishEvent(ParcelArrivedEvent(3L))
    }

    @Test
    fun `일괄 도착 처리 요청에 null 운송장이 섞여 오면 빈 운송장으로 실패 처리한다`() {
        @Suppress("UNCHECKED_CAST")
        val invoiceNumbers = listOf("INV1", null) as List<String>
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(parcel(1L, ParcelStatus.PENDING))

        val response = service.completeParcelScans(ParcelBulkCompleteRequest(invoiceNumbers))

        assertEquals(listOf(1L), response.arrived.map { it.id })
        assertEquals(listOf("" to ParcelBulkCompleteResponse.Reason.INVALID_INVOICE), response.failed.map { it.invoiceNumber to it.reason })
    }

    @Test
    fun `일괄 도착 처리는 같은 운송장을 한 번만, 운송장 번호 순으로 잠근다`() {
        service.completeParcelScans(ParcelBulkCompleteRequest(listOf("C3", "A-1", "B2", "A1")))

        val order = inOrder(parcelRepository)
        listOf("A1", "B2", "C3").forEach { order.verify(parcelRepository).findByInvoiceNumberForUpdate(InvoiceNumber.from(it)) }
        verifyNoMoreInteractions(parcelRepository)
    }

    @Test
    fun `일괄 도착 처리는 운송장마다 따로 커밋해 잠금을 얻지 못한 운송장만 실패시킨다`() {
        val first = parcel(1L, ParcelStatus.PENDING)
        val third = parcel(3L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(first)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV2"))).thenThrow(CannotAcquireLockException("Lock wait timeout exceeded"))
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV3"))).thenReturn(third)

        val response = service.completeParcelScans(ParcelBulkCompleteRequest(listOf("INV1", "INV2", "INV3")))

        assertEquals(listOf(1L, 3L), response.arrived.map { it.id })
        assertEquals(listOf("INV2" to ParcelBulkCompleteResponse.Reason.LOCK_CONFLICT), response.failed.map { it.invoiceNumber to it.reason })
        assertEquals(ParcelStatus.ARRIVED, first.status)
        assertEquals(ParcelStatus.ARRIVED, third.status)
        verify(transactionManager, times(3)).getTransaction(any())
        verify(transactionManager, times(2)).commit(any())
        verify(transactionManager).rollback(any())
    }
}
