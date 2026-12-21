package com.example.taekbaewatshongserver.domain.kiosk.entity

enum class KioskSessionType {
    DRIVER, // 택배기사 QR로 연 세션. 도착 처리에 쓴다
    CLAIMER, // 수령 QR로 연 세션. 그 사람이 가져갈 수 있는 택배 조회·회수에 쓴다
}
