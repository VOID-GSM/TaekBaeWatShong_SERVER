package com.example.taekbaewatshongserver.domain.user.entity

/**
 * 관리자(ADMIN) 유형.
 *
 * 구버전 앱이 `role == "ADMIN"`으로 관리자를 찾으므로 [Role]은 나누지 않고 이 값으로 구분한다.
 */
enum class AdminType {
    DRIVER, // 택배기사
    STAFF, // 학생생활안전부
    KIOSK, // 택배함 키오스크 기기 계정. 관리자 API 중 키오스크 스캔과 미스캔 의심 기록 업로드만 쓴다
}
