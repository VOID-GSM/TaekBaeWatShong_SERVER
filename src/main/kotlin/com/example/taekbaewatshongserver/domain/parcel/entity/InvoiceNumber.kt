package com.example.taekbaewatshongserver.domain.parcel.entity

/**
 * 요청으로 받은 운송장 번호. [from]·[fromOrNull]으로만 만들 수 있고 만들 때 [Parcel.normalizeInvoiceNumber]와 같은 규칙으로 정규화하므로,
 * 정규화하지 않은 값이나 빈 값(공백·하이픈만 있는 값 포함)으로는 만들어지지 않는다.
 *
 * 운송장 번호로 택배를 찾는 리포지토리 메서드는 문자열 대신 이 타입을 받는다.
 * 예외는 정규화 이전에 저장된 값을 그대로 읽고 바꾸는 InvoiceNumberBackfill 하나다.
 *
 * 리포지토리 파라미터로 쓰므로 `@JvmInline value class`가 아니라 일반 클래스다.
 * value class를 받는 함수는 JVM 이름이 바뀌고(mangling) 파라미터가 String으로 풀려 Spring Data가 다루기 어렵다.
 */
class InvoiceNumber private constructor(
    /** 클라이언트가 보낸 값 그대로. 오류 메시지처럼 사람이 원본과 비교해야 하는 곳에만 쓴다. */
    val raw: String,
    /** 정규화한 값. 저장과 비교에 쓴다. */
    val value: String,
) {
    // 같은 택배를 가리키면 같은 값이다. 원본 표기(하이픈·공백 위치)는 비교하지 않는다.
    override fun equals(other: Any?): Boolean = other is InvoiceNumber && value == other.value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = value

    companion object {
        fun from(raw: String): InvoiceNumber = InvoiceNumber(raw, Parcel.normalizeInvoiceNumber(raw))

        /**
         * [from]과 같은 규칙으로 만들되, 정규화하고 남는 값이 없으면 예외 대신 null을 돌려준다.
         * [ParcelException][com.example.taekbaewatshongserver.global.exception.ParcelException]이 아닌
         * 자기 집합의 예외를 던져야 하는 호출부(분실 신고)가 쓴다.
         */
        fun fromOrNull(raw: String): InvoiceNumber? = Parcel.stripInvoiceNumber(raw).takeIf { it.isNotEmpty() }?.let { InvoiceNumber(raw, it) }
    }
}
