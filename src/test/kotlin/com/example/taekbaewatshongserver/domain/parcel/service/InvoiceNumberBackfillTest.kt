package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelInvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.DataIntegrityViolationException
import java.sql.SQLIntegrityConstraintViolationException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InvoiceNumberBackfillTest {

    private val parcelRepository = mock(ParcelRepository::class.java)
    private val backfill = InvoiceNumberBackfill(parcelRepository)

    private fun givenRows(vararg rows: Pair<Long, String>) {
        `when`(parcelRepository.findAllInvoiceNumbers()).thenReturn(rows.map { (id, invoice) -> ParcelInvoiceNumber(id, invoice) })
    }

    @Test
    fun `건너뛸 행은 바꾸지 않고 나머지만 원래 값을 조건으로 바꾼다`() {
        givenRows(1L to "1234-5678", 2L to "12345678", 3L to "-", 4L to "9 9")
        `when`(parcelRepository.replaceInvoiceNumber(4L, "9 9", "99")).thenReturn(1)

        assertEquals(1, backfill.backfill())

        verify(parcelRepository).findAllInvoiceNumbers()
        verify(parcelRepository).replaceInvoiceNumber(4L, "9 9", "99")
        verifyNoMoreInteractions(parcelRepository)
    }

    @Test
    fun `정리할 행이 없으면 아무것도 바꾸지 않는다`() {
        givenRows(1L to "12345678")

        assertEquals(0, backfill.backfill())

        verify(parcelRepository).findAllInvoiceNumbers()
        verifyNoMoreInteractions(parcelRepository)
    }

    @Test
    fun `한 행이 유니크 제약에 걸려도 다음 행을 계속 처리한다`() {
        givenRows(1L to "ab-1", 2L to "cd-2")
        `when`(parcelRepository.replaceInvoiceNumber(1L, "ab-1", "ab1")).thenThrow(DataIntegrityViolationException("duplicate"))
        `when`(parcelRepository.replaceInvoiceNumber(2L, "cd-2", "cd2")).thenReturn(1)

        assertEquals(1, backfill.backfill())

        verify(parcelRepository).replaceInvoiceNumber(2L, "cd-2", "cd2")
    }

    @Test
    fun `유니크 위반이 아닌 오류가 나면 남은 행은 시도하지 않고 전체를 멈춘다`() {
        givenRows(1L to "ab-1", 2L to "cd-2")
        `when`(parcelRepository.replaceInvoiceNumber(1L, "ab-1", "ab1")).thenThrow(DataAccessResourceFailureException("connection lost"))

        assertThrows<DataAccessResourceFailureException> { backfill.backfill() }

        verify(parcelRepository, never()).replaceInvoiceNumber(2L, "cd-2", "cd2")
    }

    @Test
    fun `반영 중 연결 오류가 나도 서버 시작을 막지 않는다`() {
        givenRows(1L to "ab-1", 2L to "cd-2")
        `when`(parcelRepository.replaceInvoiceNumber(1L, "ab-1", "ab1")).thenThrow(DataAccessResourceFailureException("connection lost"))

        assertDoesNotThrow { backfill.onApplicationReady() }

        verify(parcelRepository, never()).replaceInvoiceNumber(2L, "cd-2", "cd2")
    }

    @Test
    fun `유니크 위반 원인은 운송장 번호 없이 제약 이름과 에러 코드로 남긴다`() {
        val sqlException = SQLIntegrityConstraintViolationException("Duplicate entry 'AB1' for key 'parcels.UK_invoice'", "23000", 1062)
        val e = DataIntegrityViolationException(
            "could not execute statement [Duplicate entry 'AB1' for key 'parcels.UK_invoice']",
            ConstraintViolationException("could not execute statement", sqlException, "parcels.UK_invoice"),
        )

        val cause = InvoiceNumberBackfill.describeCause(e)

        assertTrue("constraint=parcels.UK_invoice" in cause, cause)
        assertTrue("sqlState=23000" in cause, cause)
        assertTrue("errorCode=1062" in cause, cause)
        assertFalse("AB1" in cause, cause)
    }

    @Test
    fun `읽은 뒤 번호가 바뀐 행은 0건으로 세고 넘어간다`() {
        givenRows(1L to "1-2")
        `when`(parcelRepository.replaceInvoiceNumber(1L, "1-2", "12")).thenReturn(0)

        assertEquals(0, backfill.backfill())
    }

    @Test
    fun `0건으로 끝난 행이 있어도 나머지 행은 정규화 수에 센다`() {
        givenRows(1L to "1-2", 2L to "3-4")
        `when`(parcelRepository.replaceInvoiceNumber(1L, "1-2", "12")).thenReturn(0)
        `when`(parcelRepository.replaceInvoiceNumber(2L, "3-4", "34")).thenReturn(1)

        assertEquals(1, backfill.backfill())
    }

    @Test
    fun `빈 문자열로 저장된 행은 알리기만 하고 바꾸지 않는다`() {
        givenRows(1L to "")

        assertEquals(0, backfill.backfill())

        verify(parcelRepository).findAllInvoiceNumbers()
        verifyNoMoreInteractions(parcelRepository)
    }

    @Test
    fun `조회가 실패해도 서버 시작을 막지 않는다`() {
        `when`(parcelRepository.findAllInvoiceNumbers()).thenThrow(IllegalStateException("db down"))

        assertDoesNotThrow { backfill.onApplicationReady() }
    }
}
