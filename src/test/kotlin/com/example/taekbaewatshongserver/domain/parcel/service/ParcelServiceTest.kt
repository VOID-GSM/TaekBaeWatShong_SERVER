package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelClaimRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelRegisterRequest
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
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
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.security.access.AccessDeniedException
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParcelServiceTest {

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val trackingService: SmartTaekbaeTrackingService = mock(SmartTaekbaeTrackingService::class.java)
    private val eventPublisher: ApplicationEventPublisher = mock(ApplicationEventPublisher::class.java)
    private val service = ParcelService(
        parcelRepository,
        trackingService,
        eventPublisher,
    )
    private val objectMapper = Jackson2ObjectMapperBuilder.json().build<ObjectMapper>()

    private fun parcel(id: Long, status: ParcelStatus, arrivedAt: LocalDateTime? = null, claimedAt: LocalDateTime? = null) = Parcel(
        id = id,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = "INV$id",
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

        verify(parcelRepository, never()).findAllByOrderByCreatedAtDesc()
    }

    @Test
    fun `상태를 생략하면 3일이 지난 수령 택배만 뺀다`() {
        val now = LocalDateTime.now()
        `when`(parcelRepository.findAllByOrderByCreatedAtDesc()).thenReturn(
            listOf(
                parcel(1L, ParcelStatus.PENDING),
                parcel(2L, ParcelStatus.ARRIVED, now.minusDays(5)),
                parcel(3L, ParcelStatus.CLAIMED, now.minusDays(5), now.minusDays(2)),
                parcel(4L, ParcelStatus.CLAIMED, now.minusDays(5), now.minusDays(4)),
            ),
        )

        assertEquals(listOf(1L, 2L, 3L), service.getAllParcels(null).parcels.map { it.id })
    }

    @Test
    fun `내 택배 JSON에 서버 기준 방치 값이 실린다`() {
        val now = LocalDateTime.now()
        `when`(parcelRepository.findAllByOwnerOrderByCreatedAtDesc(owner)).thenReturn(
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
        `when`(parcelRepository.findByInvoiceNumber("INV1")).thenReturn(arrived)

        val response = service.claimParcel(owner, ParcelClaimRequest(" IN-V1\n"))

        assertEquals("CLAIMED", response.status)
        assertEquals(ParcelStatus.CLAIMED, arrived.status)
    }

    @Test
    fun `다른 사람의 택배는 바코드를 찍어도 수령 처리하지 않는다`() {
        val other = User(id = 2L, email = "other@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        val arrived = parcel(1L, ParcelStatus.ARRIVED, arrivedAt = LocalDateTime.now().minusHours(1))
        `when`(parcelRepository.findByInvoiceNumber("INV1")).thenReturn(arrived)

        assertThrows<AccessDeniedException> { service.claimParcel(other, ParcelClaimRequest("INV1")) }
        assertEquals(ParcelStatus.ARRIVED, arrived.status)
    }

    @Test
    fun `등록할 때도 운송장 번호의 공백과 하이픈을 지우고 저장한다`() {
        `when`(trackingService.track("CJ대한통운", "123456789012")).thenReturn(TrackingResult.Found(null))
        `when`(parcelRepository.save(any(Parcel::class.java))).thenAnswer { it.getArgument<Parcel>(0) }

        val response = service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "1234-5678 9012"))

        assertEquals("123456789012", response.invoiceNumber)
        verify(parcelRepository).existsByInvoiceNumber("123456789012")
    }

    @Test
    fun `하이픈만 있는 운송장 번호는 외부 검증 전에 거부하고 저장하지 않는다`() {
        assertThrows<ParcelException.InvalidInvoice> { service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "- -")) }

        verify(trackingService, never()).track(anyString(), anyString())
        verify(parcelRepository, never()).save(any(Parcel::class.java))
    }

    @Test
    fun `하이픈만 찍힌 바코드로 수령하면 404가 아니라 400 예외를 던진다`() {
        assertThrows<ParcelException.InvalidInvoice> { service.claimParcel(owner, ParcelClaimRequest("-")) }

        verify(parcelRepository, never()).findByInvoiceNumber(anyString())
    }

    private fun register(result: TrackingResult) = run {
        `when`(trackingService.track("CJ대한통운", "123456789012")).thenReturn(result)
        `when`(parcelRepository.save(any(Parcel::class.java))).thenAnswer { it.getArgument<Parcel>(0) }
        service.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "123456789012"))
    }

    @Test
    fun `등록할 때 조회된 배송 단계를 함께 저장한다`() {
        val response = register(TrackingResult.Found(DeliveryStage.IN_TRANSIT))

        assertEquals(ParcelStatus.PENDING, response.status)
        assertEquals(DeliveryStage.IN_TRANSIT, response.deliveryStage)
        verify(eventPublisher, never()).publishEvent(ParcelArrivedEvent(0L))
    }

    @Test
    fun `이미 배송 완료된 택배는 등록을 거부하고 저장하지 않는다`() {
        val exception = assertThrows<ParcelException.Conflict> { register(TrackingResult.Found(DeliveryStage.DELIVERED)) }

        assertEquals("이미 도착 처리된 택배입니다.", exception.message)
        verify(parcelRepository, never()).save(any(Parcel::class.java))
    }

    @Test
    fun `잘못된 운송장은 거부하고 조회할 수 없는 운송장은 등록한다`() {
        assertThrows<ParcelException.InvalidInvoice> { register(TrackingResult.InvalidInvoice) }
        assertEquals(ParcelStatus.PENDING, register(TrackingResult.Unavailable(affectsAll = true)).status)
    }

    @Test
    fun `택배사가 배송 중이어도 스캔하면 완료로 응답한다`() {
        val pending = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.IN_TRANSIT) }
        `when`(parcelRepository.findByInvoiceNumberForUpdate("INV1")).thenReturn(pending)

        val response = service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.B))

        assertEquals(ParcelStatus.ARRIVED, response.status)
        assertEquals(DeliveryStage.DELIVERED, response.deliveryStage)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
    }

    @Test
    fun `배송 완료가 조회되면 도착 알림을 보내고 이후 스캔은 구역 배정만 알린다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel)
        `when`(parcelRepository.findByInvoiceNumberForUpdate("INV1")).thenReturn(parcel)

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
        `when`(parcelRepository.findByInvoiceNumberForUpdate("INV1")).thenReturn(parcel)

        service.completeParcelScan(ParcelCompleteRequest("INV1", Zone.A))

        assertFalse(parcel.isAwaitingScan)
        verify(eventPublisher, never()).publishEvent(ParcelZoneAssignedEvent(1L))
    }
}
