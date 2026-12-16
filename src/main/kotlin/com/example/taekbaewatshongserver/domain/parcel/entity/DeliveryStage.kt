package com.example.taekbaewatshongserver.domain.parcel.entity

/**
 * 택배사가 알려 주는 배송 진행 단계. 학교 안에서의 상태인 [ParcelStatus]와는 다른 축이다.
 *
 * @property level 스마트택배 API의 진행단계 값
 */
enum class DeliveryStage(val level: Int) {
    PREPARING(1), // 배송 준비 중
    COLLECTED(2), // 집화 완료
    IN_TRANSIT(3), // 배송 중
    AT_BRANCH(4), // 지점 도착
    OUT_FOR_DELIVERY(5), // 배송 출발
    DELIVERED(6), // 배송 완료
    ;

    companion object {
        /** 스캔 정보가 없는 0이나 모르는 값이면 null. */
        fun fromLevel(level: Int?): DeliveryStage? = entries.firstOrNull { it.level == level }
    }
}
