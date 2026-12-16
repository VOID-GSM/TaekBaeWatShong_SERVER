package com.example.taekbaewatshongserver.domain.parcel.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KnownDeliveryCompanyTest {

    @Test
    fun `대표 이름과 줄임말을 띄어쓰기와 관계없이 찾는다`() {
        val expected = mapOf(
            "CJ대한통운" to "cjlogistics",
            "CJ" to "cjlogistics",
            "CJ 대한통운" to "cjlogistics",
            "우체국택배" to "epost",
            "우체국" to "epost",
            "한진택배" to "hanjin",
            "한진" to "hanjin",
            "롯데택배" to "lotte",
            "롯데" to "lotte",
            "로젠택배" to "logen",
            "로젠" to "logen",
            "GS25편의점" to "cvsnet",
            "GS25" to "cvsnet",
            "CU편의점" to "cupost",
            "CU" to "cupost",
        )

        expected.forEach { (name, code) -> assertEquals(code, KnownDeliveryCompany.find(name)?.apickCode, name) }
    }

    @Test
    fun `모르는 이름이나 다른 글자가 섞인 이름은 null이다`() {
        listOf("", "쿠팡", "CJ 홍길동", "cj").forEach { assertNull(KnownDeliveryCompany.find(it), it) }
    }
}
