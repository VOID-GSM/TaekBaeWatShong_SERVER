package com.example.taekbaewatshongserver.domain.parcel.entity

import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParcelTest {

    private val now = LocalDateTime.of(2026, 11, 30, 12, 0)

    private fun parcel(status: ParcelStatus, arrivedAt: LocalDateTime?) = Parcel(
        id = 1L,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = "604112345678",
        alias = "운동화",
        owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT),
        status = status,
        arrivedAt = arrivedAt,
    )

    @Test
    fun `도착 후 24시간 직전까지는 방치가 아니다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, now.minusHours(24).plusNanos(1))

        assertEquals(86_399L, parcel.elapsedSeconds(now))
        assertFalse(parcel.isOverdue(now))
    }

    @Test
    fun `도착 후 정확히 24시간이면 방치다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, now.minusHours(24))

        assertEquals(86_400L, parcel.elapsedSeconds(now))
        assertTrue(parcel.isOverdue(now))
    }

    @Test
    fun `자정이 지나도 24시간이 안 됐으면 방치가 아니다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, LocalDateTime.of(2026, 11, 29, 23, 0))

        assertFalse(parcel.isOverdue(LocalDateTime.of(2026, 11, 30, 0, 30)))
    }

    @Test
    fun `보관 중이 아니면 경과 시간이 없고 방치도 아니다`() {
        listOf(
            parcel(ParcelStatus.PENDING, null),
            parcel(ParcelStatus.CLAIMED, now.minusDays(5)),
            parcel(ParcelStatus.ARRIVED, null),
        ).forEach {
            assertNull(it.elapsedSeconds(now))
            assertFalse(it.isOverdue(now))
        }
    }

    @Test
    fun `도착 시각이 현재보다 뒤면 경과 시간은 0이다`() {
        assertEquals(0L, parcel(ParcelStatus.ARRIVED, now.plusMinutes(1)).elapsedSeconds(now))
    }

    @Test
    fun `운송장 번호 정규화는 공백과 하이픈만 지운다`() {
        assertEquals("604112345678", Parcel.normalizeInvoiceNumber(" 6041-1234 5678\t"))
        assertEquals("AB12", Parcel.normalizeInvoiceNumber("AB12"))
    }

    @Test
    fun `운송장 번호 정규화는 유니코드 대시 문자도 지운다`() {
        listOf("1234–5678–9012", "1234‐5678‐9012", "1234−5678−9012", "1234－5678－9012", "1234—5678—9012").forEach {
            assertEquals("123456789012", Parcel.normalizeInvoiceNumber(it))
        }
    }

    @Test
    fun `정규화하고 남는 값이 없으면 400 예외를 던진다`() {
        listOf("", "   ", "-", "- -", "–－").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { Parcel.normalizeInvoiceNumber(it) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }
}
