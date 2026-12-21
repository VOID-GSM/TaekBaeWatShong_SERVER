package com.example.taekbaewatshongserver.domain.kiosk.entity

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Duration
import java.time.LocalDateTime

/**
 * 키오스크 앞에서 QR을 확인한 사람(택배기사 또는 수령자)의 짧은 작업 세션.
 *
 * 키오스크 토큰은 "등록된 키오스크의 요청"만 증명하므로, 누가 작업하는지는 이 세션으로 구분한다.
 * 학생·선생님의 로그인 토큰을 키오스크에 넘기지 않기 위한 것이다. 토큰 원문은 저장하지 않고 해시만 둔다.
 */
@Entity
@Table(
    name = "kiosk_sessions",
    uniqueConstraints = [UniqueConstraint(name = "uk_kiosk_sessions_token_hash", columnNames = ["token_hash"])],
    indexes = [Index(name = "idx_kiosk_sessions_expires_at", columnList = "expires_at")],
)
class KioskSession(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false, length = 64, updatable = false)
    val tokenHash: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val type: KioskSessionType,

    // 세션을 연 키오스크 계정. 이 계정의 요청에서만 세션을 받는다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "kiosk_id", nullable = false, updatable = false)
    val kiosk: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_id", updatable = false)
    val driver: Driver? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claimer_id", updatable = false)
    val claimer: User? = null,

    @Column(nullable = false)
    var expiresAt: LocalDateTime,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    fun isExpired(now: LocalDateTime): Boolean = !expiresAt.isAfter(now)

    // 요청할 때마다 연장한다. 입력 없이 VALIDITY가 지나면 끊긴다.
    fun extend(now: LocalDateTime) {
        expiresAt = now.plus(VALIDITY)
    }

    companion object {
        val VALIDITY: Duration = Duration.ofMinutes(3)
    }
}
