package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.service.DriverService
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskDriverScanResponse
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class KioskDriverService(
    private val driverService: DriverService,
    private val kioskSessionService: KioskSessionService,
) {
    // 스캔 기록과 세션 발급을 한 트랜잭션으로 묶는다. 없는 QR이면 둘 다 남지 않는다.
    @Transactional
    fun scanDriverQr(kiosk: User, qrToken: String): KioskDriverScanResponse {
        val log = driverService.recordScan(kiosk, qrToken)
        val session = kioskSessionService.openForDriver(kiosk, log.driver, log.scannedAt)
        return KioskDriverScanResponse.from(log, session)
    }
}
