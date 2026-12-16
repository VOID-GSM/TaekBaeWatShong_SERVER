package com.example.taekbaewatshongserver.domain.kiosk.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.Lob
import jakarta.persistence.OneToOne
import jakarta.persistence.Table

@Entity
@Table(name = "kiosk_alert_images")
class KioskAlertImage(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "alert_id", nullable = false, unique = true, updatable = false)
    val alert: KioskAlert,

    // @Lob 기본 length(255)로는 MySQL에서 TINYBLOB이 만들어지므로 MEDIUMBLOB(최대 16MB)으로 고정한다.
    @Lob
    @Column(nullable = false, updatable = false, columnDefinition = "MEDIUMBLOB")
    val imageData: ByteArray,
) {
    companion object {
        // 2,097,152 = Spring DataSize "2MB". application.yml의 multipart 상한과 함께 바꾼다.
        const val MAX_BYTES = 2 * 1024 * 1024

        fun isJpeg(bytes: ByteArray): Boolean = bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
    }
}
