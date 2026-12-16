package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertListResponse
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertImageRepository
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertRepository
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

@Service
@Transactional(readOnly = true)
class KioskAlertService(
    private val kioskAlertRepository: KioskAlertRepository,
    private val kioskAlertImageRepository: KioskAlertImageRepository,
) {
    @Transactional
    fun createAlert(image: MultipartFile?, occurredAt: String?): KioskAlertCreateResponse {
        if (image == null || image.isEmpty) {
            throw KioskException.InvalidImage("사진 파일(image)을 첨부해 주세요.")
        }
        if (image.size > KioskAlertImage.MAX_BYTES) {
            throw KioskException.ImageTooLarge()
        }
        val bytes = image.bytes
        if (!KioskAlertImage.isJpeg(bytes)) {
            throw KioskException.InvalidImage()
        }
        val parsedOccurredAt = parseOccurredAt(occurredAt, LocalDateTime.now())

        val alert = kioskAlertRepository.save(KioskAlert(occurredAt = parsedOccurredAt))
        kioskAlertImageRepository.save(KioskAlertImage(alert = alert, imageData = bytes))

        return KioskAlertCreateResponse.from(alert)
    }

    fun getAlerts(): KioskAlertListResponse {
        val cutoff = KioskAlert.retentionCutoff(LocalDateTime.now())
        val alerts = kioskAlertRepository.findAllByOccurredAtGreaterThanEqualOrderByOccurredAtDescIdDesc(cutoff)
        return KioskAlertListResponse.from(alerts)
    }

    fun getAlertImage(alertId: Long): ByteArray {
        val alert = kioskAlertRepository.findByIdOrNull(alertId)
            ?: throw KioskException.NotFound()
        if (alert.isExpired(LocalDateTime.now())) {
            throw KioskException.NotFound()
        }
        val image = kioskAlertImageRepository.findByAlertId(alertId)
            ?: throw KioskException.NotFound()
        return image.imageData
    }

    @Transactional
    fun deleteExpiredAlerts(now: LocalDateTime): Int {
        val cutoff = KioskAlert.retentionCutoff(now)
        kioskAlertImageRepository.deleteAllOfAlertsOccurredBefore(cutoff)
        return kioskAlertRepository.deleteAllOccurredBefore(cutoff)
    }

    private fun parseOccurredAt(occurredAt: String?, now: LocalDateTime): LocalDateTime {
        if (occurredAt.isNullOrBlank()) {
            throw KioskException.InvalidOccurredAt("촬영 시각(occurredAt)을 입력해 주세요.")
        }
        val parsed = try {
            LocalDateTime.parse(occurredAt.trim())
        } catch (e: DateTimeParseException) {
            throw KioskException.InvalidOccurredAt()
        }
        if (parsed.isAfter(now.plus(KioskAlert.MAX_FUTURE_SKEW))) {
            throw KioskException.InvalidOccurredAt("촬영 시각(occurredAt)이 서버 시각보다 미래입니다.")
        }
        if (parsed.isBefore(KioskAlert.retentionCutoff(now))) {
            throw KioskException.InvalidOccurredAt("촬영 시각(occurredAt)이 보관 기간(7일)보다 오래되었습니다.")
        }
        return parsed
    }
}
