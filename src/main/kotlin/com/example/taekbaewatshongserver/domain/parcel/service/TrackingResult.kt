package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage

sealed interface TrackingResult {

    /** 조회 성공. 아직 배송 스캔 정보가 없으면 [stage]가 null이다. */
    data class Found(val stage: DeliveryStage?) : TrackingResult

    /** 택배사가 인정하지 않는 운송장 번호 */
    data object InvalidInvoice : TrackingResult

    /**
     * 조회하지 못해 운송장이 맞는지 알 수 없음.
     *
     * @property affectsAll 키·사용량·서버 연결 문제처럼 다른 운송장을 조회해도 똑같이 실패하면 true
     */
    data class Unavailable(val affectsAll: Boolean) : TrackingResult
}
