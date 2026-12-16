package com.example.taekbaewatshongserver.domain.parcel.dto.request

import jakarta.validation.Validation
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParcelInvoiceRequestValidationTest {

    private val validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `등록 요청의 운송장 번호가 비어 있으면 검증에 실패한다`() {
        val violations = validator.validate(ParcelRegisterRequest(deliveryCompany = "CJ대한통운", invoiceNumber = " "))

        assertEquals(listOf("운송장 번호를 입력해 주세요."), violations.map { it.message })
    }

    @Test
    fun `도착 처리 요청의 운송장 번호가 비어 있으면 검증에 실패한다`() {
        val violations = validator.validate(ParcelCompleteRequest(invoiceNumber = ""))

        assertEquals(listOf("운송장 번호를 입력해 주세요."), violations.map { it.message })
    }

    @Test
    fun `키오스크 스캔 요청의 운송장 번호가 비어 있으면 검증에 실패한다`() {
        val violations = validator.validate(ParcelKioskScanRequest(invoiceNumber = " "))

        assertEquals(listOf("운송장 번호를 입력해 주세요."), violations.map { it.message })
    }

    @Test
    fun `운송장 번호가 있으면 등록·도착 처리·키오스크 스캔 요청 모두 검증을 통과한다`() {
        assertTrue(validator.validate(ParcelRegisterRequest(deliveryCompany = "CJ대한통운", invoiceNumber = "123456789012")).isEmpty())
        assertTrue(validator.validate(ParcelCompleteRequest(invoiceNumber = "123456789012")).isEmpty())
        assertTrue(validator.validate(ParcelKioskScanRequest(invoiceNumber = "123456789012")).isEmpty())
    }
}
