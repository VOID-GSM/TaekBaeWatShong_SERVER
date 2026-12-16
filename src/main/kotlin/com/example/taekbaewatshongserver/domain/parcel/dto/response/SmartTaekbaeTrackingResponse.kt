package com.example.taekbaewatshongserver.domain.parcel.dto.response

/** 스마트택배 운송장 조회 응답. 조회에 실패하면 [code]와 [msg]만 온다. */
data class SmartTaekbaeTrackingResponse(
    val level: Int? = null,
    val complete: Boolean? = null,
    val completeYN: String? = null,
    val code: String? = null,
    val msg: String? = null,
)
