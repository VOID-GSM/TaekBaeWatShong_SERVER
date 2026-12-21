package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.driver.service.DriverService
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.DriverException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import kotlin.test.assertEquals

class KioskDriverServiceTest {

    private val driverService: DriverService = mock(DriverService::class.java)
    private val kioskSessionService: KioskSessionService = mock(KioskSessionService::class.java)
    private val service = KioskDriverService(driverService, kioskSessionService)

    private val kiosk = User(id = 1L, email = "kiosk@gsm.hs.kr", name = "키오스크", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.KIOSK)
    private val driver = Driver(id = 9L, driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "qr-1")
    private val scannedAt = LocalDateTime.of(2026, 12, 21, 10, 0, 0)

    @Test
    fun `키오스크 계정으로 스캔 기록을 남기고, 스캔 시각 기준으로 그 기사의 세션을 연다`() {
        `when`(driverService.recordScan(kiosk, "qr-1")).thenReturn(DriverScanLog(driver = driver, scannedBy = kiosk, scannedAt = scannedAt))
        val session = KioskSession(tokenHash = "h", type = KioskSessionType.DRIVER, kiosk = kiosk, driver = driver, expiresAt = scannedAt.plusMinutes(3))
        `when`(kioskSessionService.openForDriver(kiosk, driver, scannedAt)).thenReturn(KioskSessionService.IssuedKioskSession("token", session))

        val response = service.scanDriverQr(kiosk, "qr-1")

        assertEquals("token", response.sessionToken)
        assertEquals(scannedAt.plusMinutes(3), response.expiresAt)
        assertEquals(9L, response.driver.driverId)
        assertEquals("김택배", response.driver.driverName)
        assertEquals("CJ대한통운", response.driver.deliveryCompany)
        assertEquals(scannedAt, response.scannedAt)
    }

    @Test
    fun `없는 기사 QR이면 세션을 열지 않는다`() {
        `when`(driverService.recordScan(kiosk, "nope")).thenThrow(DriverException.NotFound())

        assertThrows<DriverException.NotFound> { service.scanDriverQr(kiosk, "nope") }

        verifyNoInteractions(kioskSessionService)
    }
}
