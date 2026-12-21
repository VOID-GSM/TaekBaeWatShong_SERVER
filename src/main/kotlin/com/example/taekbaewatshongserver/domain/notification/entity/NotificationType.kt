package com.example.taekbaewatshongserver.domain.notification.entity

enum class NotificationType {
    REGISTERED, // 택배 등록 알림
    ARRIVED, // 택배 도착 알림
    ZONE_ASSIGNED, // 구역 배정 알림
    CLAIMED, // 택배 회수(가지고 감) 알림
    UNCLAIMED_REMINDER, // 방지 일수 기반 수령 재알림
    DELEGATED, // 대리 수령인으로 지정됨 알림 (받는 사람은 주인이 아니라 대리 수령인)
    REPORT_PROGRESS_CHANGED, // 분실 신고 처리 상태 변경 알림 (받는 사람은 신고자)
    REPORT_CREATED, // 새 분실 신고 접수 알림 (받는 사람은 학생생활안전부 관리자)
}
