package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.chatbot.service.anyOf
import com.example.taekbaewatshongserver.domain.chatbot.service.eqOf
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime

class ParcelTrackingSchedulerTest {

    private val parcelRepository = mock(ParcelRepository::class.java)
    private val trackingService = mock(SmartTaekbaeTrackingService::class.java)
    private val parcelService = mock(ParcelService::class.java)
    private val scheduler = ParcelTrackingScheduler(parcelRepository, trackingService, parcelService)

    private fun givenPending(vararg results: TrackingResult) {
        val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        val parcels = results.indices.map {
            Parcel(id = it + 1L, deliveryCompany = "CJ", invoiceNumber = InvoiceNumber.from("INV${it + 1}"), alias = "운동화", owner = owner)
        }
        `when`(trackingService.isConfigured).thenReturn(true)
        `when`(
            parcelRepository.findAllByStatusAndCreatedAtGreaterThanEqualOrderByIdAsc(
                eqOf(ParcelStatus.PENDING),
                anyOf(LocalDateTime::class.java),
            ),
        ).thenReturn(parcels)
        results.forEachIndexed { i, result -> `when`(trackingService.track("CJ", "INV${i + 1}")).thenReturn(result) }
    }

    @Test
    fun `조회된 단계만 반영하고 한 건의 실패는 건너뛴다`() {
        givenPending(
            TrackingResult.Found(null),
            TrackingResult.InvalidInvoice,
            TrackingResult.Unavailable(affectsAll = false),
            TrackingResult.Found(DeliveryStage.DELIVERED),
        )

        scheduler.updateDeliveryStages()

        verify(parcelService).applyDeliveryStage(4L, DeliveryStage.DELIVERED)
        verifyNoMoreInteractions(parcelService)
    }

    @Test
    fun `한 건을 반영하다 예외가 나도 다음 택배를 계속 처리한다`() {
        givenPending(TrackingResult.Found(DeliveryStage.COLLECTED), TrackingResult.Found(DeliveryStage.IN_TRANSIT))
        `when`(parcelService.applyDeliveryStage(1L, DeliveryStage.COLLECTED)).thenThrow(IllegalStateException())

        scheduler.updateDeliveryStages()

        verify(parcelService).applyDeliveryStage(2L, DeliveryStage.IN_TRANSIT)
    }

    @Test
    fun `모두 실패할 문제면 남은 택배를 조회하지 않는다`() {
        givenPending(TrackingResult.Unavailable(affectsAll = true), TrackingResult.Found(DeliveryStage.DELIVERED))

        scheduler.updateDeliveryStages()

        verify(trackingService, never()).track("CJ", "INV2")
        verifyNoInteractions(parcelService)
    }

    @Test
    fun `키가 없으면 택배를 읽지도 않는다`() {
        scheduler.updateDeliveryStages()

        verifyNoInteractions(parcelRepository, parcelService)
    }
}
