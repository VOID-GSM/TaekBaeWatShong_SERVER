package com.example.taekbaewatshongserver.domain.driver.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.driver.repository.DriverRepository
import com.example.taekbaewatshongserver.domain.driver.repository.DriverScanLogRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.DriverException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.Optional
import kotlin.test.assertEquals

class DriverServiceTest {

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val driverRepository: DriverRepository = mock(DriverRepository::class.java)
    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val service = DriverService(driverRepository, mock(DriverScanLogRepository::class.java), parcelRepository)

    private fun parcel(id: Long, deliveryCompany: String) = Parcel(
        id = id,
        deliveryCompany = deliveryCompany,
        invoiceNumber = "INV$id",
        alias = "운동화",
        owner = owner,
    )

    @Test
    fun `기사와 같은 택배사의 택배만 표기와 관계없이 보여 준다`() {
        `when`(driverRepository.findById(7L)).thenReturn(Optional.of(Driver(id = 7L, driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "token")))
        `when`(parcelRepository.findAllAwaitingArrivalScan()).thenReturn(
            listOf(parcel(1L, "CJ"), parcel(2L, "한진"), parcel(3L, "CJ 대한통운"), parcel(4L, "쿠팡")),
        )

        val response = service.getParcels(7L)

        assertEquals("김택배", response.driverName)
        assertEquals(listOf(1L, 3L), response.parcels.map { it.id })
        assertEquals("이학생", response.parcels.first().ownerName)
    }

    @Test
    fun `없는 기사는 404다`() {
        `when`(driverRepository.findById(9L)).thenReturn(Optional.empty())

        assertThrows<DriverException.NotFound> { service.getParcels(9L) }
    }
}
