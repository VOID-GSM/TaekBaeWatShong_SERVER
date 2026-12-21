package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskSessionRepository
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelBulkCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelBulkCompleteResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelArrivedEvent
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelZoneAssignedEvent
import com.example.taekbaewatshongserver.domain.parcel.service.SmartTaekbaeTrackingService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class KioskArriveServiceTest {

    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val eventPublisher: ApplicationEventPublisher = mock(ApplicationEventPublisher::class.java)
    private val transactionManager: PlatformTransactionManager = mock(PlatformTransactionManager::class.java).also {
        `when`(it.getTransaction(ArgumentMatchers.any())).thenReturn(SimpleTransactionStatus())
    }

    // 일괄 도착 규칙을 그대로 쓰는지 확인하려고 ParcelService는 실제 객체를 쓴다.
    private val parcelService = ParcelService(
        parcelRepository,
        mock(ParcelClaimQrRepository::class.java),
        mock(SmartTaekbaeTrackingService::class.java),
        eventPublisher,
        transactionManager,
    )
    private val kioskSessionService: KioskSessionService = mock(KioskSessionService::class.java)
    private val service = KioskArriveService(kioskSessionService, parcelService)

    private val kiosk = User(id = 1L, email = "kiosk@gsm.hs.kr", name = "키오스크", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.KIOSK)
    private val owner = User(id = 2L, email = "s@gsm.hs.kr", name = "학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val driver = Driver(id = 9L, driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "qr-1")

    // Mockito 매처는 null을 돌려줘 Kotlin non-null 파라미터에 바로 넘기면 NPE가 난다. 매처를 등록한 뒤 실제 값을 넘긴다.
    private fun <T : Any> same(value: T): T {
        ArgumentMatchers.same(value)
        return value
    }

    private fun anyTime(): LocalDateTime {
        ArgumentMatchers.any(LocalDateTime::class.java)
        return LocalDateTime.MIN
    }

    private fun parcel(id: Long, status: ParcelStatus) = Parcel(
        id = id,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from("INV$id"),
        alias = "운동화",
        owner = owner,
        zone = Zone.A,
        status = status,
    )

    private fun givenSession(type: KioskSessionType, sessionDriver: Driver? = driver) {
        val session = KioskSession(
            tokenHash = "h",
            type = type,
            kiosk = kiosk,
            driver = sessionDriver,
            expiresAt = LocalDateTime.now().plusMinutes(3),
        )
        `when`(kioskSessionService.resolve(same(kiosk), same("token"), same(KioskSessionType.DRIVER), anyTime())).thenReturn(session)
    }

    @Test
    fun `기사 세션으로 도착 처리하면 택배마다 가져온 기사를 기록하고 단건과 같은 알림을 보낸다`() {
        givenSession(KioskSessionType.DRIVER)
        val pending = parcel(1L, ParcelStatus.PENDING)
        val carrierArrived = parcel(2L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        val carrierArrivedAt = carrierArrived.arrivedAt
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(pending)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV2"))).thenReturn(carrierArrived)

        val response = service.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("INV2", "INV1"), Zone.C))

        assertEquals(listOf(1L, 2L), response.arrived.map { it.id })
        assertEquals(emptyList(), response.failed)
        assertEquals(ParcelStatus.ARRIVED, pending.status)
        assertEquals(Zone.C, pending.zone)
        assertSame(driver, pending.arrivedByDriver)
        // 자동 도착 택배의 첫 스캔: 도착 시각은 그대로 두고 기사를 기록한다.
        assertFalse(carrierArrived.isAwaitingScan)
        assertEquals(carrierArrivedAt, carrierArrived.arrivedAt)
        assertSame(driver, carrierArrived.arrivedByDriver)
        verify(eventPublisher).publishEvent(ParcelArrivedEvent(1L))
        verify(eventPublisher).publishEvent(ParcelZoneAssignedEvent(2L))
        verify(eventPublisher, never()).publishEvent(ParcelArrivedEvent(2L))
    }

    @Test
    fun `일부가 실패해도 나머지는 처리하고, 실패한 택배에는 기사를 기록하지 않는다`() {
        givenSession(KioskSessionType.DRIVER)
        val pending = parcel(1L, ParcelStatus.PENDING)
        val claimed = parcel(3L, ParcelStatus.CLAIMED)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV1"))).thenReturn(pending)
        `when`(parcelRepository.findByInvoiceNumberForUpdate(InvoiceNumber.from("INV3"))).thenReturn(claimed)

        val response = service.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("INV3", "NONE", " - ", "INV1")))

        assertEquals(listOf(1L), response.arrived.map { it.id })
        assertEquals(
            listOf(
                " - " to ParcelBulkCompleteResponse.Reason.INVALID_INVOICE,
                "INV3" to ParcelBulkCompleteResponse.Reason.INVALID_STATUS,
                "NONE" to ParcelBulkCompleteResponse.Reason.NOT_FOUND,
            ),
            response.failed.map { it.invoiceNumber to it.reason },
        )
        assertSame(driver, pending.arrivedByDriver)
        assertNull(claimed.arrivedByDriver)
        assertEquals(ParcelStatus.CLAIMED, claimed.status)
    }

    @Test
    fun `정규화하면 같은 운송장은 한 번만, 운송장 번호 순으로 잠근다`() {
        givenSession(KioskSessionType.DRIVER)

        service.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("C3", "A-1", "B2", "A1", " A 1 ")))

        val order = inOrder(parcelRepository)
        listOf("A1", "B2", "C3").forEach { order.verify(parcelRepository).findByInvoiceNumberForUpdate(InvoiceNumber.from(it)) }
        verifyNoMoreInteractions(parcelRepository)
    }

    @Test
    fun `수령자 세션 토큰으로는 401이고 택배를 건드리지 않는다`() {
        val kioskSessionRepository: KioskSessionRepository = mock(KioskSessionRepository::class.java)
        val claimerSession = KioskSession(
            tokenHash = "h",
            type = KioskSessionType.CLAIMER,
            kiosk = kiosk,
            claimer = owner,
            expiresAt = LocalDateTime.now().plusMinutes(3),
        )
        `when`(kioskSessionRepository.findByTokenHash(ArgumentMatchers.anyString())).thenReturn(claimerSession)
        val serviceWithRealSession = KioskArriveService(KioskSessionService(kioskSessionRepository), parcelService)

        assertThrows<KioskException.InvalidSession> {
            serviceWithRealSession.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("INV1")))
        }

        verifyNoInteractions(parcelRepository, eventPublisher)
    }

    @Test
    fun `기사 세션이 아니거나 세션이 유효하지 않으면 401이고 택배를 건드리지 않는다`() {
        `when`(kioskSessionService.resolve(same(kiosk), same("token"), same(KioskSessionType.DRIVER), anyTime()))
            .thenThrow(KioskException.InvalidSession())

        assertThrows<KioskException.InvalidSession> {
            service.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("INV1")))
        }

        verifyNoInteractions(parcelRepository, eventPublisher)
    }

    @Test
    fun `기사가 없는 세션이 돌아오면 401이고 택배를 건드리지 않는다`() {
        givenSession(KioskSessionType.DRIVER, sessionDriver = null)

        assertThrows<KioskException.InvalidSession> {
            service.arrive(kiosk, "token", ParcelBulkCompleteRequest(listOf("INV1")))
        }

        verifyNoInteractions(parcelRepository, eventPublisher)
    }
}
