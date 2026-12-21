package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResult
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertListResponse
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertImageRepository
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertRepository
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

@Service
@Transactional(readOnly = true)
class KioskAlertService(
    private val kioskAlertRepository: KioskAlertRepository,
    private val kioskAlertImageRepository: KioskAlertImageRepository,
    private val kioskAlertCreator: KioskAlertCreator,
) {
    // 재전송 경합에서 진 경우, 상대 트랜잭션이 커밋한 기록을 재조회로 볼 수 있어야 하므로 READ_COMMITTED를 쓴다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun createAlert(image: MultipartFile?, occurredAt: String?, eventId: String? = null): KioskAlertCreateResult {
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
        val normalizedEventId = normalizeEventId(eventId)

        normalizedEventId?.let { kioskAlertRepository.findByEventId(it) }?.let {
            return KioskAlertCreateResult(KioskAlertCreateResponse.from(it), created = false)
        }

        val saved = try {
            kioskAlertCreator.create(parsedOccurredAt, normalizedEventId, bytes)
        } catch (e: DataIntegrityViolationException) {
            val existing = normalizedEventId?.let { kioskAlertRepository.findByEventId(it) } ?: throw e
            return KioskAlertCreateResult(KioskAlertCreateResponse.from(existing), created = false)
        }
        return KioskAlertCreateResult(KioskAlertCreateResponse.from(saved), created = true)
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

    private fun normalizeEventId(eventId: String?): String? {
        val trimmed = eventId?.trim()?.ifEmpty { null } ?: return null
        if (trimmed.length > KioskAlert.MAX_EVENT_ID_LENGTH) {
            throw KioskException.InvalidEventId()
        }
        return trimmed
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
