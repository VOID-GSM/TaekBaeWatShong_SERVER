package com.example.taekbaewatshongserver.domain.driver.repository

import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface DriverScanLogRepository : JpaRepository<DriverScanLog, Long> {
    @Modifying(flushAutomatically = true)
    @Query("delete from DriverScanLog l where l.scannedBy = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
