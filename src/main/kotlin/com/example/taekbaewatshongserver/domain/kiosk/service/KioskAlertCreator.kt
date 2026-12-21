package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertImageRepository
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskAlertRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 기록과 사진 저장만 별도 트랜잭션으로 분리한다.
 *
 * 같은 사건 ID로 동시에 재전송돼 유니크 제약에 걸리면 이 트랜잭션만 롤백되고, 호출한 쪽은 먼저 저장된 기록을 다시 조회할 수 있다.
 */
@Component
class KioskAlertCreator(
    private val kioskAlertRepository: KioskAlertRepository,
    private val kioskAlertImageRepository: KioskAlertImageRepository,
) {
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun create(occurredAt: LocalDateTime, eventId: String?, imageData: ByteArray): KioskAlert {
        val alert = kioskAlertRepository.save(KioskAlert(occurredAt = occurredAt, eventId = eventId))
        kioskAlertImageRepository.save(KioskAlertImage(alert = alert, imageData = imageData))
        return alert
    }
}
