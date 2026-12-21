package com.example.taekbaewatshongserver.domain.kiosk.repository

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface KioskSessionRepository : JpaRepository<KioskSession, Long> {
    fun findByTokenHash(tokenHash: String): KioskSession?

    @Modifying(flushAutomatically = true)
    @Query("delete from KioskSession s where s.kiosk = :kiosk")
    fun deleteAllOfKiosk(@Param("kiosk") kiosk: User): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from KioskSession s where s.kiosk = :kiosk and s.tokenHash = :tokenHash")
    fun deleteByKioskAndTokenHash(@Param("kiosk") kiosk: User, @Param("tokenHash") tokenHash: String): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from KioskSession s where s.expiresAt <= :now")
    fun deleteAllExpired(@Param("now") now: LocalDateTime): Int
}
