package com.example.taekbaewatshongserver.global.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.client.j2se.MatrixToImageWriter
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.util.Base64

object QrImageGenerator {

    private const val IMAGE_SIZE = 300

    /** [content]를 담은 300×300 PNG QR을 `<img src>`에 바로 넣을 수 있는 data URL로 만든다. */
    fun toDataUrl(content: String): String {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, IMAGE_SIZE, IMAGE_SIZE)
        val png = ByteArrayOutputStream().use {
            MatrixToImageWriter.writeToStream(matrix, "PNG", it)
            it.toByteArray()
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png)
    }
}
