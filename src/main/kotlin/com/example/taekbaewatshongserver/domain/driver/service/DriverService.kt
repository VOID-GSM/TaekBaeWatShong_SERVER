package com.example.taekbaewatshongserver.domain.driver.service

import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrCreateRequest
import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrScanRequest
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrCreateResponse
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrScanResponse
import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.driver.repository.DriverRepository
import com.example.taekbaewatshongserver.domain.driver.repository.DriverScanLogRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.DriverException
import com.example.taekbaewatshongserver.global.qr.QrImageGenerator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional(readOnly = true)
class DriverService(
    private val driverRepository: DriverRepository,
    private val driverScanLogRepository: DriverScanLogRepository,
) {

    @Transactional
    fun createQr(request: DriverQrCreateRequest): DriverQrCreateResponse {
        val driver = driverRepository.save(
            Driver(
                driverName = request.driverName,
                deliveryCompany = request.deliveryCompany,
                qrToken = UUID.randomUUID().toString(),
            ),
        )

        return DriverQrCreateResponse.from(driver, QrImageGenerator.toDataUrl(driver.qrToken))
    }

    @Transactional
    fun scan(user: User, request: DriverQrScanRequest): DriverQrScanResponse = DriverQrScanResponse.from(recordScan(user, request.qrToken))

    /** 관리자 앱과 키오스크가 같은 규칙으로 기사를 찾고 스캔 기록을 남긴다. 키오스크에서는 [user]가 키오스크 계정이다. */
    @Transactional
    fun recordScan(user: User, qrToken: String): DriverScanLog {
        val driver = driverRepository.findByQrToken(qrToken)
            ?: throw DriverException.NotFound()

        return driverScanLogRepository.save(DriverScanLog(driver = driver, scannedBy = user))
    }
}
