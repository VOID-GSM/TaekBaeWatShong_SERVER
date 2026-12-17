package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelInvoiceNumber
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InvoiceNumberBackfillPlanTest {

    private fun plan(vararg rows: Pair<Long, String>) = InvoiceNumberBackfillPlan.of(rows.map { (id, invoice) -> ParcelInvoiceNumber(id, invoice) })

    @Test
    fun `이미 정규화된 행만 있으면 할 일이 없다`() {
        val plan = plan(1L to "123456789012", 2L to "AB12")

        assertTrue(plan.isEmpty)
        assertEquals(0, plan.skippedCount)
    }

    @Test
    fun `공백과 대시가 섞인 행은 정규화한 값으로 바꾼다`() {
        val plan = plan(1L to "1234-5678-9012", 2L to "AB12", 3L to " 6041 1234\u001D5678 ")

        assertEquals(
            listOf(
                InvoiceNumberBackfillPlan.Update(1L, "1234-5678-9012", "123456789012"),
                InvoiceNumberBackfillPlan.Update(3L, " 6041 1234\u001D5678 ", "604112345678"),
            ),
            plan.updates,
        )
        assertEquals(0, plan.skippedCount)
    }

    @Test
    fun `정규화하면 빈 값이 되는 행은 건너뛴다`() {
        val plan = plan(1L to "-", 2L to " – ", 3L to "1-2")

        assertEquals(listOf(1L, 2L), plan.emptyIds)
        assertEquals(listOf(3L), plan.updates.map { it.id })
        assertEquals(2, plan.skippedCount)
    }

    @Test
    fun `이미 정규화된 값으로 저장된 행이 있으면 예전 행을 건너뛴다`() {
        val plan = plan(1L to "1234-5678", 2L to "12345678")

        assertTrue(plan.updates.isEmpty())
        assertEquals(listOf(InvoiceNumberBackfillPlan.Collision("12345678", listOf(1L), listOf(2L))), plan.collisions)
        assertEquals(1, plan.skippedCount)
    }

    @Test
    fun `예전 행끼리 같은 값이 되면 모두 건너뛰고 나머지는 바꾼다`() {
        val plan = plan(5L to "1234 5678", 2L to "1234-5678", 3L to "9-9")

        assertEquals(listOf(InvoiceNumberBackfillPlan.Collision("12345678", listOf(2L, 5L), emptyList())), plan.collisions)
        assertEquals(listOf(InvoiceNumberBackfillPlan.Update(3L, "9-9", "99")), plan.updates)
        assertEquals(2, plan.skippedCount)
    }

    @Test
    fun `빈 문자열로 이미 저장된 행은 바꾸지 않고 확인 대상으로만 남긴다`() {
        val plan = plan(1L to "", 2L to "1-2")

        assertEquals(listOf(1L), plan.alreadyEmptyIds)
        assertEquals(listOf(2L), plan.updates.map { it.id })
        assertTrue(plan.emptyIds.isEmpty())
        assertEquals(0, plan.skippedCount)
    }

    @Test
    fun `빈 문자열로 저장된 행만 있어도 알릴 것이 있으므로 빈 계획이 아니다`() {
        val plan = plan(1L to "")

        assertFalse(plan.isEmpty)
        assertTrue(plan.updates.isEmpty())
    }
}
