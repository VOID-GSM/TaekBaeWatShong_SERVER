package com.example.taekbaewatshongserver.domain.parcel.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import jakarta.persistence.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Entity
@Table(name = "parcels")
class Parcel(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false)
    val deliveryCompany: String,

    @Column(nullable = false, unique = true)
    val invoiceNumber: String,

    @Column(nullable = false)
    var alias: String,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    val owner: User,

    @Enumerated(EnumType.STRING)
    var zone: Zone? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ParcelStatus = ParcelStatus.PENDING,

    var arrivedAt: LocalDateTime? = null,

    var claimedAt: LocalDateTime? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    val unclaimedDays: Int
        get() = if (status == ParcelStatus.ARRIVED && arrivedAt != null) {
            ChronoUnit.DAYS.between(arrivedAt!!.toLocalDate(), LocalDate.now()).toInt()
        } else {
            0
        }

    /** 도착 후 흐른 시간(초). 보관 중(ARRIVED)이 아니거나 도착 시각이 없으면 null. */
    fun elapsedSeconds(now: LocalDateTime): Long? = arrivedAt
        ?.takeIf { status == ParcelStatus.ARRIVED }
        ?.let { ChronoUnit.SECONDS.between(it, now).coerceAtLeast(0) }

    /** 방치 여부. 방치 순위 조회와 같은 [OVERDUE_HOURS] 기준이다. */
    fun isOverdue(now: LocalDateTime): Boolean = elapsedSeconds(now)?.let { it >= OVERDUE_HOURS * 3600 } ?: false

    fun markAsArrived(assignedZone: Zone? = null) {
        if (this.status != ParcelStatus.PENDING) {
            throw ParcelException.InvalidStatus("도착 대기(PENDING) 상태의 택배만 스캔 완료할 수 있습니다. (현재 상태: ${this.status})")
        }
        this.status = ParcelStatus.ARRIVED
        this.arrivedAt = LocalDateTime.now()
        assignedZone?.let { this.zone = it }
    }

    fun updateZone(newZone: Zone) {
        this.zone = newZone
    }

    fun markAsClaimed() {
        if (this.status != ParcelStatus.ARRIVED) {
            throw ParcelException.InvalidStatus("도착 완료(ARRIVED) 상태의 택배만 수령 처리할 수 있습니다. (현재 상태: ${this.status})")
        }
        this.status = ParcelStatus.CLAIMED
        this.claimedAt = LocalDateTime.now()
    }

    companion object {
        const val OVERDUE_HOURS = 24L

        /**
         * 카메라·스캐너로 읽은 값과 직접 입력한 값이 같은 택배를 가리키도록 공백과 하이픈을 지운다.
         * 지우고 나서 남는 값이 없으면 400으로 거부한다.
         */
        fun normalizeInvoiceNumber(raw: String): String = raw.filterNot { it.isWhitespace() || it.isDash() }
            .ifEmpty { throw ParcelException.InvalidInvoice("운송장 번호를 입력해 주세요.") }

        // 쇼핑몰에서 복사하거나 IME로 입력하면 en dash(–), 전각 하이픈(－), 마이너스 기호(−)가 섞여 들어온다.
        private fun Char.isDash(): Boolean = category == CharCategory.DASH_PUNCTUATION || this == '−'
    }
}
