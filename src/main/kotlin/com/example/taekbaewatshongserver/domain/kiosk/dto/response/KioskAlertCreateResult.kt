package com.example.taekbaewatshongserver.domain.kiosk.dto.response

data class KioskAlertCreateResult(
    val alert: KioskAlertCreateResponse,
    val created: Boolean,
)
