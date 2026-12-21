package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelBulkCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelBulkCompleteResponse
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * 키오스크 기사 세션으로 기사가 가져온 택배를 한 번에 도착 처리하고, 가져온 기사를 함께 기록한다.
 *
 * 택배마다 관리자 일괄 도착([ParcelService.completeParcelScans])과 같은 규칙과 트랜잭션 경계를 쓴다.
 */
@Service
@Transactional(readOnly = true)
class KioskArriveService(
    private val kioskSessionService: KioskSessionService,
    private val parcelService: ParcelService,
) {
    // 일괄 도착은 운송장마다 따로 커밋하므로 바깥 트랜잭션을 열지 않는다. 세션 확인·연장은 그 전에 자체 트랜잭션으로 커밋된다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun arrive(kiosk: User, sessionToken: String?, request: ParcelBulkCompleteRequest): ParcelBulkCompleteResponse {
        val session = kioskSessionService.resolve(kiosk, sessionToken, KioskSessionType.DRIVER)
        val driver = session.driver ?: throw KioskException.InvalidSession()
        return parcelService.completeParcelScans(request, driver)
    }
}
