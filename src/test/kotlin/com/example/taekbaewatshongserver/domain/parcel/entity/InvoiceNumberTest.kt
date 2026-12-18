package com.example.taekbaewatshongserver.domain.parcel.entity

import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class InvoiceNumberTest {

    @Test
    fun `만들 때 정규화하고 보낸 값도 그대로 갖고 있다`() {
        val invoiceNumber = InvoiceNumber.from(" 6041-1234 5678\t")

        assertEquals("604112345678", invoiceNumber.value)
        assertEquals(" 6041-1234 5678\t", invoiceNumber.raw)
        assertEquals(Parcel.normalizeInvoiceNumber(" 6041-1234 5678\t"), invoiceNumber.value)
    }

    @Test
    fun `정규화한 값이 같으면 보낸 표기가 달라도 같은 운송장 번호다`() {
        assertEquals(InvoiceNumber.from("6041-1234-5678"), InvoiceNumber.from("604112345678"))
        assertEquals(InvoiceNumber.from("6041-1234-5678").hashCode(), InvoiceNumber.from("604112345678").hashCode())
        assertNotEquals(InvoiceNumber.from("604112345678"), InvoiceNumber.from("604112345679"))
    }

    @Test
    fun `공백·하이픈만 있는 값으로는 만들 수 없다`() {
        listOf("", "   ", "-", "- -", "–－").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { InvoiceNumber.from(it) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }
}
