package com.example.taekbaewatshongserver.domain.kiosk.repository

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface KioskAlertImageRepository : JpaRepository<KioskAlertImage, Long> {
    fun findByAlertId(alertId: Long): KioskAlertImage?

    @Modifying(flushAutomatically = true)
    @Query(
        """
        delete from KioskAlertImage i
        where i.alert.id in (select a.id from KioskAlert a where a.occurredAt < :cutoff)
        """,
    )
    fun deleteAllOfAlertsOccurredBefore(@Param("cutoff") cutoff: LocalDateTime): Int
}
