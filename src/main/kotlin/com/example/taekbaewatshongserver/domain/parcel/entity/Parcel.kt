package com.example.taekbaewatshongserver.domain.parcel.entity

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import jakarta.persistence.*
import org.hibernate.annotations.DynamicUpdate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

// 자동 배송 조회와 스캔·구역 배정·수령이 겹쳐도 서로 바꾸지 않은 컬럼을 옛 값으로 덮어쓰지 않게 한다.
@DynamicUpdate
@Entity
@Table(name = "parcels")
class Parcel(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @Column(nullable = false)
    val deliveryCompany: String,

    invoiceNumber: InvoiceNumber,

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

    // 주인이 지정한 대리 수령인. 키오스크에서 주인 대신 이 택배를 가져갈 수 있다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delegate_id")
    var delegate: User? = null,

    // 실제로 가져간 사람. 주인이 아닐 수 있다(대리 수령). 이 컬럼이 생기기 전에 수령한 택배는 null이다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claimed_by_id")
    var claimedBy: User? = null,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),

    // 택배사에서 마지막으로 조회한 단계. 응답에는 currentDeliveryStage를 쓴다.
    @Enumerated(EnumType.STRING)
    var deliveryStage: DeliveryStage? = null,

    // 이 컬럼이 생기기 전에 도착한 택배는 null이고, 모두 스캔으로 도착했다.
    @Enumerated(EnumType.STRING)
    var arrivalSource: ArrivalSource? = null,
) {
    // 키오스크 기사 세션으로 스캔했을 때 이 택배를 가져온 기사. 그 밖의 경로로 도착했거나 이 컬럼이 생기기 전에 도착한 택배는 null이다.
    // 도착 처리 메서드에서만 바꾼다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arrived_by_driver_id")
    var arrivedByDriver: Driver? = null
        protected set

    // InvoiceNumber를 거쳐 생성되므로 하이픈·공백이 섞인 값은 저장되지 않는다.
    // DB에서 읽을 때는 kotlin-jpa가 만든 인자 없는 생성자를 쓰고 이 초기화식은 실행되지 않아, 정규화 이전에 저장된 행도 예외 없이 읽힌다.
    @Column(nullable = false, unique = true)
    val invoiceNumber: String = invoiceNumber.value

    /** 보여 줄 배송 단계. 도착 처리된 택배는 택배사 조회 결과와 관계없이 배송 완료다. */
    val currentDeliveryStage: DeliveryStage?
        get() = if (status == ParcelStatus.PENDING) deliveryStage else DeliveryStage.DELIVERED

    /** 택배사 배송 완료로 도착 처리됐지만 아직 스캔하지 않은 택배인지 여부 */
    val isAwaitingScan: Boolean
        get() = status == ParcelStatus.ARRIVED && arrivalSource == ArrivalSource.CARRIER

    /** 도착 후 흐른 시간(초). 보관 중(ARRIVED)이 아니거나 도착 시각이 없으면 null. */
    fun elapsedSeconds(now: LocalDateTime): Long? = arrivedAt
        ?.takeIf { status == ParcelStatus.ARRIVED }
        ?.let { ChronoUnit.SECONDS.between(it, now).coerceAtLeast(0) }

    /**
     * 도착 후 찾아가지 않은 일수. 날짜가 아니라 도착 후 흐른 [HOURS_PER_UNCLAIMED_DAY]시간 단위로 센다.
     * 23:50에 도착한 택배는 다음 날 23:50부터 1이다. 보관 중(ARRIVED)이 아니거나 도착 시각이 없으면 0.
     * 재알림·방치 여부·방치 순위가 모두 이 값을 기준으로 한다.
     */
    fun unclaimedDays(now: LocalDateTime): Int = elapsedSeconds(now)?.let { (it / SECONDS_PER_UNCLAIMED_DAY).toInt() } ?: 0

    /** 방치 여부. [unclaimedDays]가 [OVERDUE_DAYS] 이상이면 방치다. 방치 순위 조회는 같은 기준을 [overdueArrivedAtThreshold]로 DB에서 거른다. */
    fun isOverdue(now: LocalDateTime): Boolean = unclaimedDays(now) >= OVERDUE_DAYS

    /** [driver]는 키오스크 기사 세션으로 스캔했을 때 가져온 기사다. */
    fun markAsArrived(assignedZone: Zone? = null, driver: Driver? = null) {
        if (this.status != ParcelStatus.PENDING) {
            throw ParcelException.InvalidStatus("도착 대기(PENDING) 상태의 택배만 스캔 완료할 수 있습니다. (현재 상태: ${this.status})")
        }
        arrive(ArrivalSource.SCAN)
        assignedZone?.let { this.zone = it }
        this.arrivedByDriver = driver
    }

    /**
     * 택배사 배송 완료로 이미 도착한 택배의 첫 스캔을 기록한다. 도착 시각은 바꾸지 않는다.
     * 실물을 가져온 것은 이 스캔 때이므로 [driver]도 이때 기록한다.
     */
    fun confirmArrivalByScan(assignedZone: Zone? = null, driver: Driver? = null) {
        if (!isAwaitingScan) {
            throw ParcelException.InvalidStatus("이미 스캔 처리된 택배입니다. (현재 상태: ${this.status})")
        }
        this.arrivalSource = ArrivalSource.SCAN
        assignedZone?.let { this.zone = it }
        this.arrivedByDriver = driver
    }

    /**
     * 택배사에서 조회한 단계를 반영하고, 배송 완료면 도착 처리한다. 이미 도착한 택배는 바꾸지 않는다.
     *
     * @return 이번 호출로 도착 처리됐으면 true
     */
    fun updateDeliveryStage(stage: DeliveryStage): Boolean {
        if (this.status != ParcelStatus.PENDING) return false

        this.deliveryStage = stage
        if (stage != DeliveryStage.DELIVERED) return false

        arrive(ArrivalSource.CARRIER)
        return true
    }

    private fun arrive(source: ArrivalSource) {
        this.status = ParcelStatus.ARRIVED
        this.arrivedAt = LocalDateTime.now()
        this.arrivalSource = source
    }

    fun updateZone(newZone: Zone) {
        this.zone = newZone
    }

    fun changeAlias(newAlias: String) {
        this.alias = newAlias
    }

    /**
     * 잘못 등록한 택배를 지우는 용도라, 실물이 학교 보관함에 들어오기 전인 택배만 허락한다.
     * 도착 대기(PENDING)이거나, 택배사 배송 완료로만 도착 처리되고 키오스크 첫 스캔·구역 배정을 거치지 않은 택배다.
     * 집으로 배송된 운송장을 잘못 등록하면 등록하자마자 ARRIVED가 되므로 이 경우도 지울 수 있어야 한다.
     */
    fun checkDeletable() {
        val beforeFirstScan = isAwaitingScan && zone == null
        if (this.status != ParcelStatus.PENDING && !beforeFirstScan) {
            throw ParcelException.InvalidStatus("도착 대기 중이거나 키오스크에서 아직 스캔하지 않은 택배만 삭제할 수 있습니다. (현재 상태: ${this.status})")
        }
    }

    /** [newDelegate]가 null이면 지정을 해제한다. */
    fun changeDelegate(newDelegate: User?) {
        if (this.status == ParcelStatus.CLAIMED) {
            throw ParcelException.InvalidStatus("이미 수령 완료된 택배입니다.")
        }
        this.delegate = newDelegate
    }

    fun canBeClaimedBy(user: User): Boolean = user.id == owner.id || (delegate != null && user.id == delegate?.id)

    fun markAsClaimed(claimer: User) {
        if (this.status != ParcelStatus.ARRIVED) {
            throw ParcelException.InvalidStatus("도착 완료(ARRIVED) 상태의 택배만 수령 처리할 수 있습니다. (현재 상태: ${this.status})")
        }
        this.status = ParcelStatus.CLAIMED
        this.claimedAt = LocalDateTime.now()
        this.claimedBy = claimer
    }

    companion object {
        /** 미수령 하루로 세는 경과 시간 */
        const val HOURS_PER_UNCLAIMED_DAY = 24L
        private const val SECONDS_PER_UNCLAIMED_DAY = HOURS_PER_UNCLAIMED_DAY * 3600

        /** 이 일수 이상 찾아가지 않으면 방치다. */
        const val OVERDUE_DAYS = 1
        const val OVERDUE_HOURS = OVERDUE_DAYS * HOURS_PER_UNCLAIMED_DAY

        /**
         * [now] 기준으로 방치인 택배의 도착 시각 상한. `arrivedAt <= 이 값`인 ARRIVED 택배가 정확히 [isOverdue]가 true인 택배다.
         * 방치 순위처럼 DB에서 걸러야 하는 조회가 [isOverdue]와 같은 경계를 쓰도록 여기서만 계산한다.
         */
        fun overdueArrivedAtThreshold(now: LocalDateTime): LocalDateTime = now.minusHours(OVERDUE_HOURS)

        /**
         * 카메라·스캐너로 읽은 값과 직접 입력한 값이 같은 택배를 가리키도록 공백, 하이픈, 보이지 않는 서식 문자를 지운다.
         * 지우고 나서 남는 값이 없으면 400으로 거부한다.
         */
        fun normalizeInvoiceNumber(raw: String): String = stripInvoiceNumber(raw)
            .ifEmpty { throw ParcelException.InvalidInvoice("운송장 번호를 입력해 주세요.") }

        /**
         * [normalizeInvoiceNumber]와 같은 규칙으로 지우기만 하고, 남는 값이 없어도 예외를 던지지 않는다.
         * 정규화 이전에 저장된 행을 정리할 때 빈 값을 건너뛰려고 쓴다.
         */
        fun stripInvoiceNumber(raw: String): String = buildString {
            raw.codePoints().forEach { if (!it.isStripped()) appendCodePoint(it) }
        }

        // 복사한 값이나 바코드 payload에는 제로폭 공백(U+200B)·BOM(U+FEFF)·soft hyphen(U+00AD) 같은 서식 문자(Cf)가 섞여 들어온다.
        // 서식 문자와 대시는 보조 평면에도 있어서(U+E0001, U+10EAD 등) Char가 아니라 코드 포인트로 본다. 공백은 모두 BMP 문자다.
        // 쇼핑몰에서 복사하거나 IME로 입력하면 en dash(–), 전각 하이픈(－), 마이너스 기호(−)가 섞여 들어온다.
        private fun Int.isStripped(): Boolean = when (Character.getType(this).toByte()) {
            Character.FORMAT, Character.DASH_PUNCTUATION -> true
            else -> this == '−'.code || (Character.isBmpCodePoint(this) && toChar().isWhitespace())
        }
    }
}
