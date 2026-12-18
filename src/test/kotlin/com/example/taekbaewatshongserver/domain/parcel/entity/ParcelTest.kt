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
    fun `예전 행 정리용 함수는 정규화와 같은 문자를 지우고 빈 값이어도 예외를 던지지 않는다`() {
        // Char.isWhitespace는 Character.isWhitespace || isSpaceChar라 U+000B, U+001C~U+001F, 줄 바꿈 없는 공백도 지운다.
        val stripped = listOf('\u000B', '\u001C', '\u001D', '\u001E', '\u001F', '\u00A0', '\u2007', '\u202F', '\u2028', '\u2029', '\u3000')
        stripped.forEach {
            assertEquals("AB", Parcel.stripInvoiceNumber("A${it}B"))
            assertEquals("AB", Parcel.normalizeInvoiceNumber("A${it}B"))
        }
        // U+0085(NEL)는 제어 문자(Cc)라 공백으로도 서식 문자로도 보지 않는다. SQL 문자 클래스도 이것을 빼야 한다.
        assertEquals("A\u0085B", Parcel.stripInvoiceNumber("A\u0085B"))
        assertEquals("", Parcel.stripInvoiceNumber(" - "))
    }

    @Test
    fun `운송장 번호 정규화는 보이지 않는 서식 문자도 지운다`() {
        // 제로폭 공백, BOM, soft hyphen, word joiner, 제로폭 비결합자, 왼쪽에서 오른쪽 표시
        listOf('\u200B', '\uFEFF', '\u00AD', '\u2060', '\u200C', '\u200E').forEach {
            assertEquals("604112345678", Parcel.stripInvoiceNumber("${it}6041${it}12345678$it"))
            assertEquals("604112345678", Parcel.normalizeInvoiceNumber("${it}6041${it}12345678$it"))
        }
    }

    @Test
    fun `보이지 않는 문자만 있으면 정규화 후 빈 값이라 400 예외를 던진다`() {
        val e = assertThrows<ParcelException.InvalidInvoice> { Parcel.normalizeInvoiceNumber("\u200B\uFEFF \u2060") }
        assertEquals("운송장 번호를 입력해 주세요.", e.message)
    }

    @Test
    fun `정규화하고 남는 값이 없으면 400 예외를 던진다`() {
        listOf("", "   ", "-", "- -", "–－").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { Parcel.normalizeInvoiceNumber(it) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }

    @Test
    fun `택배사가 아직 배송 중이어도 스캔하면 배송 완료로 보인다`() {
        val parcel = parcel(ParcelStatus.PENDING, null)
        parcel.updateDeliveryStage(DeliveryStage.IN_TRANSIT)
        assertEquals(DeliveryStage.IN_TRANSIT, parcel.currentDeliveryStage)

        parcel.markAsArrived(Zone.A)

        assertEquals(ParcelStatus.ARRIVED, parcel.status)
        assertEquals(DeliveryStage.DELIVERED, parcel.currentDeliveryStage)
    }

    @Test
    fun `스캔한 뒤 늦게 들어온 배송 중 조회 결과는 무시한다`() {
        val parcel = parcel(ParcelStatus.PENDING, null)
        parcel.markAsArrived(Zone.A)

        assertFalse(parcel.updateDeliveryStage(DeliveryStage.IN_TRANSIT))
        assertEquals(ParcelStatus.ARRIVED, parcel.status)
        assertEquals(DeliveryStage.DELIVERED, parcel.currentDeliveryStage)
    }

    @Test
    fun `스캔하지 않아도 택배사가 배송 완료면 도착 처리된다`() {
        val parcel = parcel(ParcelStatus.PENDING, null)

        assertTrue(parcel.updateDeliveryStage(DeliveryStage.DELIVERED))
        assertEquals(ParcelStatus.ARRIVED, parcel.status)
        assertTrue(parcel.arrivedAt != null && parcel.isAwaitingScan)
    }

    @Test
    fun `자동 도착한 택배는 한 번만 더 스캔할 수 있고 도착 시각은 그대로다`() {
        val parcel = parcel(ParcelStatus.PENDING, null)
        parcel.updateDeliveryStage(DeliveryStage.DELIVERED)
        val arrivedAt = parcel.arrivedAt

        parcel.confirmArrivalByScan(Zone.B)

        assertEquals(Zone.B, parcel.zone)
        assertEquals(arrivedAt, parcel.arrivedAt)
        assertThrows<ParcelException.InvalidStatus> { parcel.confirmArrivalByScan(Zone.C) }
        assertThrows<ParcelException.InvalidStatus> { parcel.markAsArrived(Zone.C) }
    }

    @Test
    fun `출처가 없는 기존 도착 택배는 스캔된 것으로 보고 배송 완료다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, now)

        assertFalse(parcel.isAwaitingScan)
        assertEquals(DeliveryStage.DELIVERED, parcel.currentDeliveryStage)
    }
}
