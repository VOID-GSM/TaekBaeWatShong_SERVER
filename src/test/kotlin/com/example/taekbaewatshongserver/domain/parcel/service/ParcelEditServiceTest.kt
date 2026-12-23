package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelAliasUpdateRequest
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.security.access.AccessDeniedException
import kotlin.test.assertEquals

class ParcelEditServiceTest {

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val stranger = User(id = 2L, email = "other@gsm.hs.kr", name = "김타인", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val notificationRepository: NotificationRepository = mock(NotificationRepository::class.java)
    private val reportRepository: ReportRepository = mock(ReportRepository::class.java)
    private val service = ParcelEditService(parcelRepository, notificationRepository, reportRepository)

    private fun parcel(id: Long, status: ParcelStatus) = Parcel(
        id = id,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from("INV$id"),
        alias = "운동화",
        owner = owner,
        status = status,
    )

    @Test
    fun `도착 전 내 택배를 삭제하면 알림을 먼저 지우고 택배를 지운다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel)

        service.deleteParcel(owner, 1L)

        val order = inOrder(notificationRepository, parcelRepository)
        order.verify(notificationRepository).deleteAllByParcel(parcel)
        order.verify(parcelRepository).delete(parcel)
    }

    @Test
    fun `택배사 배송 완료로만 도착하고 스캔 전인 내 택배도 알림을 먼저 지우고 삭제한다`() {
        val parcel = parcel(1L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel)

        service.deleteParcel(owner, 1L)

        val order = inOrder(notificationRepository, parcelRepository)
        order.verify(notificationRepository).deleteAllByParcel(parcel)
        order.verify(parcelRepository).delete(parcel)
    }

    @Test
    fun `택배사 배송 완료 후 키오스크에서 스캔한 택배와 분실 신고가 있는 스캔 전 택배는 삭제하지 않는다`() {
        val scanned = parcel(1L, ParcelStatus.PENDING).apply {
            updateDeliveryStage(DeliveryStage.DELIVERED)
            confirmArrivalByScan(Zone.A)
        }
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(scanned)
        assertThrows<ParcelException.InvalidStatus> { service.deleteParcel(owner, 1L) }

        val reported = parcel(2L, ParcelStatus.PENDING).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }
        `when`(parcelRepository.findByIdForUpdate(2L)).thenReturn(reported)
        `when`(reportRepository.existsByParcel(reported)).thenReturn(true)
        assertThrows<ParcelException.InvalidStatus> { service.deleteParcel(owner, 2L) }

        verifyNoInteractions(notificationRepository)
        verify(parcelRepository, never()).delete(any(Parcel::class.java))
    }

    @Test
    fun `없는 택배 삭제는 404, 남의 택배 삭제는 403이고 아무것도 지우지 않는다`() {
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel(1L, ParcelStatus.PENDING))

        assertThrows<ParcelException.NotFound> { service.deleteParcel(owner, 99L) }
        assertThrows<AccessDeniedException> { service.deleteParcel(stranger, 1L) }

        verifyNoInteractions(notificationRepository)
        verify(parcelRepository, never()).delete(any(Parcel::class.java))
    }

    @Test
    fun `스캔으로 도착했거나 수령한 택배와 분실 신고가 있는 택배는 삭제하지 않는다`() {
        listOf(ParcelStatus.ARRIVED, ParcelStatus.CLAIMED).forEach { status ->
            `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel(1L, status))
            assertThrows<ParcelException.InvalidStatus> { service.deleteParcel(owner, 1L) }
        }
        val reported = parcel(2L, ParcelStatus.PENDING)
        `when`(parcelRepository.findByIdForUpdate(2L)).thenReturn(reported)
        `when`(reportRepository.existsByParcel(reported)).thenReturn(true)
        assertThrows<ParcelException.InvalidStatus> { service.deleteParcel(owner, 2L) }

        verifyNoInteractions(notificationRepository)
        verify(parcelRepository, never()).delete(any(Parcel::class.java))
    }

    @Test
    fun `별칭은 앞뒤 공백을 지우고 바꾸며 남의 택배는 바꾸지 않는다`() {
        val parcel = parcel(1L, ParcelStatus.CLAIMED)
        `when`(parcelRepository.findByIdForUpdate(1L)).thenReturn(parcel)

        assertThrows<AccessDeniedException> { service.updateAlias(stranger, 1L, ParcelAliasUpdateRequest("남의 것")) }
        assertEquals("운동화", parcel.alias)
        assertThrows<ParcelException.NotFound> { service.updateAlias(owner, 99L, ParcelAliasUpdateRequest("책")) }

        val response = service.updateAlias(owner, 1L, ParcelAliasUpdateRequest("  책  "))

        assertEquals("책", response.alias)
        assertEquals("책", parcel.alias)
    }
}
