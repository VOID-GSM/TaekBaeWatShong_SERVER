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

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    private fun parcel(status: ParcelStatus, arrivedAt: LocalDateTime?) = Parcel(
        id = 1L,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from("604112345678"),
        alias = "운동화",
        owner = owner,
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
    fun `23시 50분에 도착한 택배는 다음 날 아침에는 미수령 0일이고 방치가 아니다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, LocalDateTime.of(2026, 11, 29, 23, 50))
        val nextMorning = LocalDateTime.of(2026, 11, 30, 8, 0)

        assertEquals(0, parcel.unclaimedDays(nextMorning))
        assertFalse(parcel.isOverdue(nextMorning))
    }

    @Test
    fun `23시 50분에 도착한 택배는 다음 날 23시 50분부터 미수령 1일이고 방치다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, LocalDateTime.of(2026, 11, 29, 23, 50))

        assertEquals(0, parcel.unclaimedDays(LocalDateTime.of(2026, 11, 30, 23, 49, 59)))
        assertEquals(1, parcel.unclaimedDays(LocalDateTime.of(2026, 11, 30, 23, 50)))
        assertTrue(parcel.isOverdue(LocalDateTime.of(2026, 11, 30, 23, 50)))
    }

    @Test
    fun `미수령 일수는 24시간을 채울 때마다 1씩 는다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, now.minusHours(48))

        assertEquals(1, parcel.unclaimedDays(now.minusNanos(1)))
        assertEquals(2, parcel.unclaimedDays(now))
        assertEquals(4, parcel.unclaimedDays(now.plusHours(48)))
    }

    @Test
    fun `보관 중이 아니거나 도착 전이면 미수령 일수는 0이다`() {
        listOf(
            parcel(ParcelStatus.PENDING, null),
            parcel(ParcelStatus.CLAIMED, now.minusDays(5)),
            parcel(ParcelStatus.ARRIVED, null),
            parcel(ParcelStatus.ARRIVED, now.plusMinutes(1)),
        ).forEach { assertEquals(0, it.unclaimedDays(now)) }
    }

    @Test
    fun `방치 순위 조회의 도착 시각 상한은 방치 여부와 같은 경계다`() {
        val threshold = Parcel.overdueArrivedAtThreshold(now)

        listOf(threshold.minusNanos(1), threshold, threshold.plusNanos(1), threshold.plusSeconds(1)).forEach { arrivedAt ->
            val parcel = parcel(ParcelStatus.ARRIVED, arrivedAt)
            assertEquals(!arrivedAt.isAfter(threshold), parcel.isOverdue(now), arrivedAt.toString())
            assertEquals(parcel.isOverdue(now), parcel.unclaimedDays(now) >= Parcel.OVERDUE_DAYS, arrivedAt.toString())
        }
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
        // 보조 평면 대시(U+10EAD, 서로게이트 쌍)도 지운다.
        assertEquals("AB", Parcel.stripInvoiceNumber("A\uD803\uDEADB"))
    }

    @Test
    fun `예전 행 정리용 함수는 정규화와 같은 문자를 지우고 빈 값이어도 예외를 던지지 않는다`() {
        // Char.isWhitespace는 Character.isWhitespace || isSpaceChar라 U+000B, U+001C~U+001F, 줄 바꿈 없는 공백도 지운다.
        val stripped = listOf('\u000B', '\u001C', '\u001D', '\u001E', '\u001F', '\u00A0', '\u2007', '\u202F', '\u2028', '\u2029', '\u3000')
        stripped.forEach {
            assertEquals("AB", Parcel.stripInvoiceNumber("A${it}B"))
            assertEquals("AB", Parcel.normalizeInvoiceNumber("A${it}B"))
        }
        // U+0085(NEL)은 공백으로 보지 않는다. SQL 문자 클래스도 이것을 빼야 한다.
        assertEquals("A\u0085B", Parcel.stripInvoiceNumber("A\u0085B"))
        assertEquals("", Parcel.stripInvoiceNumber(" - "))
    }

    @Test
    fun `운송장 번호 정규화는 보이지 않는 서식 문자도 지운다`() {
        // 제로폭 공백, soft hyphen, BOM, word joiner, 제로폭 비결합자, 좌→우 표시
        listOf('\u200B', '\u00AD', '\uFEFF', '\u2060', '\u200C', '\u200E').forEach {
            val label = "U+%04X".format(it.code)
            assertEquals("123456789012", Parcel.stripInvoiceNumber("1234${it}5678${it}9012"), label)
            assertEquals("123456789012", Parcel.normalizeInvoiceNumber("${it}123456789012$it"), label)
        }
        // 보조 평면 서식 문자(U+E0001, 서로게이트 쌍)도 지운다.
        assertEquals("AB", Parcel.stripInvoiceNumber("A\uDB40\uDC01B"))
    }

    @Test
    fun `서식 문자만 있는 운송장 번호는 빈 값으로 400 예외를 던진다`() {
        listOf("\u200B", "\uFEFF \u00AD", "\u2060-\u200B").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { Parcel.normalizeInvoiceNumber(it) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }

    @Test
    fun `정규화하고 남는 값이 없으면 400 예외를 던진다`() {
        listOf("", "   ", "-", "- -", "–－").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> { Parcel.normalizeInvoiceNumber(it) }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }

    @Test
    fun `택배를 만들 때 운송장 번호를 정규화해 저장한다`() {
        val parcel = Parcel(deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from(" 6041-1234 5678	"), alias = "운동화", owner = owner)

        assertEquals("604112345678", parcel.invoiceNumber)
    }

    @Test
    fun `공백·하이픈만 있는 운송장 번호로는 택배를 만들 수 없다`() {
        listOf("", "   ", "-", " - ").forEach {
            val e = assertThrows<ParcelException.InvalidInvoice> {
                Parcel(deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from(it), alias = "운동화", owner = owner)
            }
            assertEquals("운송장 번호를 입력해 주세요.", e.message)
        }
    }

    @Test
    fun `JPA가 쓰는 인자 없는 생성자는 정규화 초기화식을 실행하지 않는다`() {
        // DB에서 읽을 때 Hibernate가 이 생성자로 만든 뒤 필드를 채운다. 초기화식이 실행되면 정규화 이전에 저장된 빈 값 행을 읽다가 예외가 난다.
        val loaded = Parcel::class.java.getDeclaredConstructor().newInstance()
        val field = Parcel::class.java.getDeclaredField("invoiceNumber").apply { isAccessible = true }
        assertNull(field.get(loaded))

        // Hibernate처럼 필드에 예전 값을 넣으면 그대로 읽힌다.
        field.set(loaded, "6041-1234 5678")
        assertEquals("6041-1234 5678", loaded.invoiceNumber)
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

    private fun carrierArrived() = parcel(ParcelStatus.PENDING, null).apply { updateDeliveryStage(DeliveryStage.DELIVERED) }

    @Test
    fun `도착 전 택배와 택배사 배송 완료로만 도착하고 스캔 전인 택배는 삭제할 수 있다`() {
        parcel(ParcelStatus.PENDING, null).checkDeletable()
        carrierArrived().checkDeletable()
    }

    @Test
    fun `스캔했거나 구역이 배정됐거나 수령한 택배는 삭제할 수 없다`() {
        val scannedWithoutZone = carrierArrived().apply { confirmArrivalByScan() }
        val scannedWithZone = carrierArrived().apply { confirmArrivalByScan(Zone.A) }
        val zoneAssignedOnly = carrierArrived().apply { updateZone(Zone.B) }
        val arrivedByScan = parcel(ParcelStatus.PENDING, null).apply { markAsArrived() }
        val legacyArrived = parcel(ParcelStatus.ARRIVED, now)
        val claimed = carrierArrived().apply { markAsClaimed(owner) }

        listOf(scannedWithoutZone, scannedWithZone, zoneAssignedOnly, arrivedByScan, legacyArrived, claimed).forEach {
            assertThrows<ParcelException.InvalidStatus> { it.checkDeletable() }
        }
    }

    @Test
    fun `출처가 없는 기존 도착 택배는 스캔된 것으로 보고 배송 완료다`() {
        val parcel = parcel(ParcelStatus.ARRIVED, now)

        assertFalse(parcel.isAwaitingScan)
        assertEquals(DeliveryStage.DELIVERED, parcel.currentDeliveryStage)
    }
}
