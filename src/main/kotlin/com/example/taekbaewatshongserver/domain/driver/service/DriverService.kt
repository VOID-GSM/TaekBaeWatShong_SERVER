package com.example.taekbaewatshongserver.domain.driver.service

import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrCreateRequest
import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrScanRequest
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverParcelListResponse
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrCreateResponse
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrScanResponse
import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.driver.repository.DriverRepository
import com.example.taekbaewatshongserver.domain.driver.repository.DriverScanLogRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.parcel.service.KnownDeliveryCompany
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
    private val parcelRepository: ParcelRepository,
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

    /**
     * 택배와 기사를 잇는 정보가 없으므로, 기사와 같은 택배사의 택배 중 도착 스캔이 필요한 것을 그 기사의 택배로 본다.
     * 택배사 이름은 자유 입력이라 [KnownDeliveryCompany.isSame]으로 비교한다.
     */
    fun getParcels(driverId: Long): DriverParcelListResponse {
        val driver = driverRepository.findById(driverId)
            .orElseThrow { DriverException.NotFound("존재하지 않는 택배기사입니다.") }

        val parcels = parcelRepository.findAllAwaitingArrivalScan()
            .filter { KnownDeliveryCompany.isSame(it.deliveryCompany, driver.deliveryCompany) }

        return DriverParcelListResponse.of(driver, parcels)
    }
}
