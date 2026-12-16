package com.example.taekbaewatshongserver.domain.kiosk.entity

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KioskAlertImageTest {

    private fun bytesOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `JPEG 시그니처 FF D8 FF로 시작하면 JPEG이다`() {
        assertTrue(KioskAlertImage.isJpeg(bytesOf(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10)))
        assertTrue(KioskAlertImage.isJpeg(bytesOf(0xFF, 0xD8, 0xFF)))
    }

    @Test
    fun `PNG 시그니처는 JPEG이 아니다`() {
        assertFalse(KioskAlertImage.isJpeg(bytesOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
    }

    @Test
    fun `3바이트보다 짧으면 JPEG이 아니다`() {
        assertFalse(KioskAlertImage.isJpeg(ByteArray(0)))
        assertFalse(KioskAlertImage.isJpeg(bytesOf(0xFF)))
        assertFalse(KioskAlertImage.isJpeg(bytesOf(0xFF, 0xD8)))
    }

    @Test
    fun `크기 상한은 Spring DataSize 2MB와 같은 2,097,152바이트다`() {
        assertEquals(2_097_152, KioskAlertImage.MAX_BYTES)
    }
}
