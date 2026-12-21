package com.example.taekbaewatshongserver.domain.kiosk.repository

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface KioskAlertRepository : JpaRepository<KioskAlert, Long> {
    fun findAllByOccurredAtGreaterThanEqualOrderByOccurredAtDescIdDesc(cutoff: LocalDateTime): List<KioskAlert>

    fun findByEventId(eventId: String): KioskAlert?

    // 이미지가 FK로 참조하므로 KioskAlertImageRepository.deleteAllOfAlertsOccurredBefore를 같은 cutoff로 먼저 호출해야 한다.
    @Modifying(flushAutomatically = true)
    @Query("delete from KioskAlert a where a.occurredAt < :cutoff")
    fun deleteAllOccurredBefore(@Param("cutoff") cutoff: LocalDateTime): Int
}
