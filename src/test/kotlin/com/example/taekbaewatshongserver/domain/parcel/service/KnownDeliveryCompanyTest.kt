package com.example.taekbaewatshongserver.domain.parcel.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnownDeliveryCompanyTest {

    @Test
    fun `대표 이름과 줄임말을 띄어쓰기와 관계없이 찾는다`() {
        val expected = mapOf(
            "CJ대한통운" to "04",
            "CJ" to "04",
            "CJ 대한통운" to "04",
            "우체국택배" to "01",
            "우체국" to "01",
            "한진택배" to "05",
            "한진" to "05",
            "롯데택배" to "08",
            "롯데" to "08",
            "로젠택배" to "06",
            "로젠" to "06",
            "GS25편의점" to "24",
            "GS25" to "24",
            "CU편의점" to "46",
            "CU" to "46",
        )

        expected.forEach { (name, code) -> assertEquals(code, KnownDeliveryCompany.find(name)?.smartTaekbaeCode, name) }
    }

    @Test
    fun `모르는 이름이나 다른 글자가 섞인 이름은 null이다`() {
        listOf("", "쿠팡", "CJ 홍길동", "cj").forEach { assertNull(KnownDeliveryCompany.find(it), it) }
    }

    @Test
    fun `표기가 달라도 같은 택배사면 같고, 모르는 택배사는 공백을 지운 이름으로 비교한다`() {
        assertTrue(KnownDeliveryCompany.isSame("CJ", "CJ대한통운"))
        assertTrue(KnownDeliveryCompany.isSame("CJ 대한통운", "CJ"))
        assertTrue(KnownDeliveryCompany.isSame("쿠팡 로지스", "쿠팡로지스"))
        assertTrue(KnownDeliveryCompany.isSame("CJ\u00A0대한통운", "CJ"))
        assertFalse(KnownDeliveryCompany.isSame("CJ", "한진"))
        assertFalse(KnownDeliveryCompany.isSame("CJ", "CJ로지스"))
        assertFalse(KnownDeliveryCompany.isSame("쿠팡", "쿠팡로지스"))
    }
}
