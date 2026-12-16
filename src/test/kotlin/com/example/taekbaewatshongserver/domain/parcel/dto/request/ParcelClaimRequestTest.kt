package com.example.taekbaewatshongserver.domain.parcel.dto.request

import jakarta.validation.Validation
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParcelClaimRequestTest {

    private val validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `운송장 번호가 비어 있으면 검증에 실패한다`() {
        listOf("", "   ").forEach { invoiceNumber ->
            val violations = validator.validate(ParcelClaimRequest(invoiceNumber))

            assertEquals(listOf("운송장 번호를 입력해 주세요."), violations.map { it.message })
        }
    }

    @Test
    fun `운송장 번호가 있으면 검증을 통과한다`() {
        assertTrue(validator.validate(ParcelClaimRequest("123456789012")).isEmpty())
    }
}
