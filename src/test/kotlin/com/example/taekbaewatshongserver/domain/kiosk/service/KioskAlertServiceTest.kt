package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertImageRepository
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertRepository
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockMultipartFile
import java.time.LocalDateTime
import java.util.Optional
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KioskAlertServiceTest {

    private val kioskAlertRepository: KioskAlertRepository = mock(KioskAlertRepository::class.java)
    private val kioskAlertImageRepository: KioskAlertImageRepository = mock(KioskAlertImageRepository::class.java)
    private val service = KioskAlertService(
        kioskAlertRepository,
        kioskAlertImageRepository,
        KioskAlertCreator(kioskAlertRepository, kioskAlertImageRepository),
    )

    // Mockito 매처·캡처는 null을 돌려줘 Kotlin non-null 파라미터에 바로 넘기면 NPE가 난다. 매처를 등록한 뒤 더미 값을 넘긴다.
    private fun anyTime(): LocalDateTime {
        ArgumentMatchers.any(LocalDateTime::class.java)
        return LocalDateTime.MIN
    }

    private fun captureTime(captor: ArgumentCaptor<LocalDateTime>): LocalDateTime {
        captor.capture()
        return LocalDateTime.MIN
    }

    private val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun jpegOf(size: Int): ByteArray = ByteArray(size).also { jpegHeader.copyInto(it) }

    private fun imageOf(bytes: ByteArray, contentType: String = "image/jpeg") = MockMultipartFile(
        "image",
        "alert.jpg",
        contentType,
        bytes,
    )

    private fun recentOccurredAt(): String = LocalDateTime.now().minusMinutes(1).withNano(0).toString()

    private fun stubSaves() {
        `when`(kioskAlertRepository.save(ArgumentMatchers.any(KioskAlert::class.java))).thenAnswer {
            val alert = it.getArgument<KioskAlert>(0)
            KioskAlert(id = 1L, occurredAt = alert.occurredAt, createdAt = alert.createdAt, eventId = alert.eventId)
        }
        `when`(kioskAlertImageRepository.save(ArgumentMatchers.any(KioskAlertImage::class.java))).thenAnswer {
            it.getArgument<KioskAlertImage>(0)
        }
    }

    private fun savedImage(): KioskAlertImage {
        val captor = ArgumentCaptor.forClass(KioskAlertImage::class.java)
        verify(kioskAlertImageRepository).save(captor.capture())
        return captor.value
    }

    private fun assertNothingSaved() {
        verifyNoInteractions(kioskAlertRepository, kioskAlertImageRepository)
    }

    // ---- createAlert: 성공 ----

    @Test
    fun `정상 업로드는 기록과 사진을 저장하고 저장된 기록 id를 돌려준다`() {
        stubSaves()
        val bytes = jpegOf(1024)
        val occurredAt = LocalDateTime.now().minusMinutes(3).withNano(0)

        val response = service.createAlert(imageOf(bytes), occurredAt.toString())

        assertEquals(1L, response.alert.id)
        assertTrue(response.created)
        val alertCaptor = ArgumentCaptor.forClass(KioskAlert::class.java)
        verify(kioskAlertRepository).save(alertCaptor.capture())
        assertEquals(occurredAt, alertCaptor.value.occurredAt)
        val image = savedImage()
        assertContentEquals(bytes, image.imageData)
        assertEquals(1L, image.alert.id)
    }

    @Test
    fun `기록을 먼저 저장한 뒤 사진을 저장한다`() {
        stubSaves()

        service.createAlert(imageOf(jpegOf(16)), recentOccurredAt())

        val order = inOrder(kioskAlertRepository, kioskAlertImageRepository)
        order.verify(kioskAlertRepository).save(ArgumentMatchers.any(KioskAlert::class.java))
        order.verify(kioskAlertImageRepository).save(ArgumentMatchers.any(KioskAlertImage::class.java))
    }

    @Test
    fun `정확히 2,097,152바이트는 허용한다`() {
        stubSaves()

        service.createAlert(imageOf(jpegOf(KioskAlertImage.MAX_BYTES)), recentOccurredAt())

        assertEquals(KioskAlertImage.MAX_BYTES, savedImage().imageData.size)
    }

    @Test
    fun `Content-Type이 octet-stream이어도 바이트가 JPEG이면 허용한다`() {
        stubSaves()

        service.createAlert(imageOf(jpegOf(16), "application/octet-stream"), recentOccurredAt())

        savedImage()
    }

    @Test
    fun `occurredAt 앞뒤 공백과 초 생략, 소수 초 형식을 허용한다`() {
        stubSaves()
        val base = LocalDateTime.now().minusMinutes(2).withSecond(0).withNano(0)

        listOf(" ${base.withSecond(0)} ", base.toString(), "${base.toLocalDate()}T${base.toLocalTime()}:00.123").forEach {
            service.createAlert(imageOf(jpegOf(16)), it)
        }
    }

    @Test
    fun `서버 시각보다 5분 이내로 미래인 occurredAt은 허용한다`() {
        stubSaves()

        service.createAlert(imageOf(jpegOf(16)), LocalDateTime.now().plusMinutes(4).withNano(0).toString())

        savedImage()
    }

    // ---- createAlert: 사건 ID(재전송) ----

    private fun savedAlert(): KioskAlert {
        val captor = ArgumentCaptor.forClass(KioskAlert::class.java)
        verify(kioskAlertRepository).save(captor.capture())
        return captor.value
    }

    @Test
    fun `처음 보는 사건 ID면 앞뒤 공백을 지워 함께 저장하고 created를 true로 준다`() {
        stubSaves()

        val result = service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "  event-1  ")

        assertTrue(result.created)
        assertEquals(1L, result.alert.id)
        assertEquals("event-1", savedAlert().eventId)
    }

    @Test
    fun `이미 저장된 사건 ID면 새로 저장하지 않고 그 기록 ID를 created false로 준다`() {
        `when`(kioskAlertRepository.findByEventId("event-1"))
            .thenReturn(KioskAlert(id = 7L, occurredAt = LocalDateTime.now().minusMinutes(5), eventId = "event-1"))

        val result = service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "event-1")

        assertFalse(result.created)
        assertEquals(7L, result.alert.id)
        verify(kioskAlertRepository, never()).save(ArgumentMatchers.any(KioskAlert::class.java))
        verifyNoInteractions(kioskAlertImageRepository)
    }

    @Test
    fun `같은 사건 ID가 동시에 와서 유니크 제약에 걸리면 먼저 저장된 기록을 created false로 준다`() {
        val existing = KioskAlert(id = 8L, occurredAt = LocalDateTime.now().minusMinutes(1), eventId = "event-1")
        `when`(kioskAlertRepository.findByEventId("event-1")).thenReturn(null, existing)
        `when`(kioskAlertRepository.save(ArgumentMatchers.any(KioskAlert::class.java)))
            .thenThrow(DataIntegrityViolationException("Duplicate entry 'event-1'"))

        val result = service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "event-1")

        assertFalse(result.created)
        assertEquals(8L, result.alert.id)
        verifyNoInteractions(kioskAlertImageRepository)
    }

    @Test
    fun `사건 ID 없이 저장하다 무결성 오류가 나면 다시 조회하지 않고 그대로 던진다`() {
        `when`(kioskAlertRepository.save(ArgumentMatchers.any(KioskAlert::class.java)))
            .thenThrow(DataIntegrityViolationException("other"))

        assertThrows<DataIntegrityViolationException> { service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), null) }

        verify(kioskAlertRepository, never()).findByEventId(ArgumentMatchers.anyString())
    }

    @Test
    fun `사건 ID가 공백뿐이면 보내지 않은 것으로 보고 조회 없이 저장한다`() {
        stubSaves()

        val result = service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "   ")

        assertTrue(result.created)
        assertNull(savedAlert().eventId)
        verify(kioskAlertRepository, never()).findByEventId(ArgumentMatchers.anyString())
    }

    @Test
    fun `사건 ID는 64자까지 허용하고 65자면 400이며 아무것도 저장하지 않는다`() {
        stubSaves()
        service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "a".repeat(64))

        val e = assertThrows<KioskException.InvalidEventId> {
            service.createAlert(imageOf(jpegOf(16)), recentOccurredAt(), "a".repeat(65))
        }

        assertEquals(HttpStatus.BAD_REQUEST, e.status)
        assertEquals("사건 ID(eventId)는 64자 이하여야 합니다.", e.message)
        verify(kioskAlertRepository).save(ArgumentMatchers.any(KioskAlert::class.java))
    }

    // ---- createAlert: 사진 검증 ----

    @Test
    fun `image가 없으면 400 사진 첨부 안내`() {
        val e = assertThrows<KioskException.InvalidImage> { service.createAlert(null, recentOccurredAt()) }

        assertEquals(HttpStatus.BAD_REQUEST, e.status)
        assertEquals("사진 파일(image)을 첨부해 주세요.", e.message)
        assertNothingSaved()
    }

    @Test
    fun `image가 0바이트면 400 사진 첨부 안내`() {
        val e = assertThrows<KioskException.InvalidImage> { service.createAlert(imageOf(ByteArray(0)), recentOccurredAt()) }

        assertEquals("사진 파일(image)을 첨부해 주세요.", e.message)
        assertNothingSaved()
    }

    @Test
    fun `2,097,153바이트면 413`() {
        val e = assertThrows<KioskException.ImageTooLarge> {
            service.createAlert(imageOf(jpegOf(KioskAlertImage.MAX_BYTES + 1)), recentOccurredAt())
        }

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, e.status)
        assertEquals("파일 크기는 2MB 이하여야 합니다.", e.message)
        assertNothingSaved()
    }

    @Test
    fun `Content-Type이 image jpeg여도 바이트가 PNG면 400`() {
        val e = assertThrows<KioskException.InvalidImage> { service.createAlert(imageOf(pngHeader, "image/jpeg"), recentOccurredAt()) }

        assertEquals(HttpStatus.BAD_REQUEST, e.status)
        assertEquals("JPEG 형식의 사진만 올릴 수 있습니다.", e.message)
        assertNothingSaved()
    }

    @Test
    fun `3바이트 미만이면 JPEG이 아니므로 400`() {
        val e = assertThrows<KioskException.InvalidImage> {
            service.createAlert(imageOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte())), recentOccurredAt())
        }

        assertEquals("JPEG 형식의 사진만 올릴 수 있습니다.", e.message)
    }

    @Test
    fun `사진과 occurredAt이 모두 틀리면 사진 오류가 먼저 나온다`() {
        assertThrows<KioskException.InvalidImage> { service.createAlert(imageOf(pngHeader), "abc") }
    }

    // ---- createAlert: occurredAt 검증 ----

    @Test
    fun `occurredAt이 없거나 공백이면 400 입력 안내`() {
        listOf(null, "", "   ").forEach {
            val e = assertThrows<KioskException.InvalidOccurredAt> { service.createAlert(imageOf(jpegOf(16)), it) }

            assertEquals(HttpStatus.BAD_REQUEST, e.status)
            assertEquals("촬영 시각(occurredAt)을 입력해 주세요.", e.message)
        }
        assertNothingSaved()
    }

    @Test
    fun `occurredAt 형식이 ISO 로컬 시각이 아니면 400 형식 오류`() {
        listOf(
            "2026-12-16 14:30:00",
            "2026-12-16T14:30:00+09:00",
            "2026-12-16T14:30:00Z",
            "1734330600",
            "abc",
        ).forEach {
            val e = assertThrows<KioskException.InvalidOccurredAt>(it) { service.createAlert(imageOf(jpegOf(16)), it) }

            assertEquals("촬영 시각(occurredAt) 형식이 올바르지 않습니다. 예: 2026-12-16T14:30:00", e.message)
        }
        assertNothingSaved()
    }

    @Test
    fun `서버 시각보다 5분 넘게 미래면 400`() {
        val e = assertThrows<KioskException.InvalidOccurredAt> {
            service.createAlert(imageOf(jpegOf(16)), LocalDateTime.now().plusMinutes(6).withNano(0).toString())
        }

        assertEquals("촬영 시각(occurredAt)이 서버 시각보다 미래입니다.", e.message)
        assertNothingSaved()
    }

    @Test
    fun `보관 기간 7일보다 오래된 occurredAt이면 400`() {
        val e = assertThrows<KioskException.InvalidOccurredAt> {
            service.createAlert(imageOf(jpegOf(16)), LocalDateTime.now().minusDays(7).minusMinutes(1).withNano(0).toString())
        }

        assertEquals("촬영 시각(occurredAt)이 보관 기간(7일)보다 오래되었습니다.", e.message)
        assertNothingSaved()
    }

    // ---- getAlerts ----

    @Test
    fun `목록은 지금 기준 7일 cutoff로 조회하고 필드를 그대로 옮긴다`() {
        val occurredAt = LocalDateTime.of(2026, 12, 16, 14, 30, 0)
        val createdAt = LocalDateTime.of(2026, 12, 16, 14, 30, 2)
        `when`(kioskAlertRepository.findAllByOccurredAtGreaterThanEqualOrderByOccurredAtDescIdDesc(anyTime()))
            .thenReturn(listOf(KioskAlert(id = 3L, occurredAt = occurredAt, createdAt = createdAt)))

        val before = LocalDateTime.now()
        val response = service.getAlerts()
        val after = LocalDateTime.now()

        val captor = ArgumentCaptor.forClass(LocalDateTime::class.java)
        verify(kioskAlertRepository).findAllByOccurredAtGreaterThanEqualOrderByOccurredAtDescIdDesc(captureTime(captor))
        assertTrue(!captor.value.isBefore(KioskAlert.retentionCutoff(before)) && !captor.value.isAfter(KioskAlert.retentionCutoff(after)))
        val row = response.alerts.single()
        assertEquals(3L, row.id)
        assertEquals(occurredAt, row.occurredAt)
        assertEquals(createdAt, row.createdAt)
    }

    @Test
    fun `기록이 없으면 빈 목록`() {
        `when`(kioskAlertRepository.findAllByOccurredAtGreaterThanEqualOrderByOccurredAtDescIdDesc(anyTime()))
            .thenReturn(emptyList())

        assertTrue(service.getAlerts().alerts.isEmpty())
    }

    // ---- getAlertImage ----

    @Test
    fun `사진 조회는 저장된 바이트를 그대로 돌려준다`() {
        val alert = KioskAlert(id = 5L, occurredAt = LocalDateTime.now().minusDays(1))
        val bytes = jpegOf(64)
        `when`(kioskAlertRepository.findById(5L)).thenReturn(Optional.of(alert))
        `when`(kioskAlertImageRepository.findByAlertId(5L)).thenReturn(KioskAlertImage(id = 9L, alert = alert, imageData = bytes))

        assertContentEquals(bytes, service.getAlertImage(5L))
    }

    @Test
    fun `기록이 없으면 404`() {
        `when`(kioskAlertRepository.findById(5L)).thenReturn(Optional.empty())

        val e = assertThrows<KioskException.NotFound> { service.getAlertImage(5L) }

        assertEquals(HttpStatus.NOT_FOUND, e.status)
        assertEquals("존재하지 않거나 보관 기간이 지난 기록입니다.", e.message)
    }

    @Test
    fun `7일 지난 기록은 아직 삭제 전이어도 404`() {
        val alert = KioskAlert(id = 5L, occurredAt = LocalDateTime.now().minusDays(7).minusMinutes(1))
        `when`(kioskAlertRepository.findById(5L)).thenReturn(Optional.of(alert))

        assertThrows<KioskException.NotFound> { service.getAlertImage(5L) }
        verifyNoInteractions(kioskAlertImageRepository)
    }

    @Test
    fun `기록은 있으나 사진 행이 없으면 404`() {
        val alert = KioskAlert(id = 5L, occurredAt = LocalDateTime.now().minusDays(1))
        `when`(kioskAlertRepository.findById(5L)).thenReturn(Optional.of(alert))
        `when`(kioskAlertImageRepository.findByAlertId(5L)).thenReturn(null)

        assertThrows<KioskException.NotFound> { service.getAlertImage(5L) }
    }

    // ---- deleteExpiredAlerts ----

    @Test
    fun `만료 삭제는 같은 cutoff로 사진을 먼저 지우고 기록을 지운 뒤 기록 수를 돌려준다`() {
        val now = LocalDateTime.of(2026, 12, 16, 15, 0, 0)
        val cutoff = KioskAlert.retentionCutoff(now)
        `when`(kioskAlertImageRepository.deleteAllOfAlertsOccurredBefore(cutoff)).thenReturn(2)
        `when`(kioskAlertRepository.deleteAllOccurredBefore(cutoff)).thenReturn(3)

        val deleted = service.deleteExpiredAlerts(now)

        assertEquals(3, deleted)
        val order = inOrder(kioskAlertImageRepository, kioskAlertRepository)
        order.verify(kioskAlertImageRepository).deleteAllOfAlertsOccurredBefore(cutoff)
        order.verify(kioskAlertRepository).deleteAllOccurredBefore(cutoff)
    }
}
