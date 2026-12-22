package com.example.taekbaewatshongserver.domain.parcel.repository

import com.example.taekbaewatshongserver.domain.parcel.entity.ArrivalSource
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.util.Optional

interface ParcelRepository : JpaRepository<Parcel, Long> {

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    override fun findById(id: Long): Optional<Parcel>

    // 운송장 번호 조회는 InvoiceNumber만 받아 정규화하지 않은 문자열로는 조회할 수 없게 한다. 값은 SpEL로 꺼내 바인딩한다.
    @Query("select p from Parcel p where p.invoiceNumber = :#{#invoiceNumber.value}")
    fun findByInvoiceNumber(@Param("invoiceNumber") invoiceNumber: InvoiceNumber): Parcel?

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByOwnerOrderByCreatedAtDesc(owner: User): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByOwnerAndStatusOrderByCreatedAtDesc(owner: User, status: ParcelStatus): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByOwnerAndStatusAndClaimedAtGreaterThanEqualOrderByCreatedAtDesc(
        owner: User,
        status: ParcelStatus,
        claimedAt: LocalDateTime,
    ): List<Parcel>

    // 수령한 지 오래된 택배를 뺀 내 택배 목록. claimedAt이 비어 있는 수령 택배는 비교가 참이 아니므로 빠진다.
    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    @Query(
        """
        SELECT p FROM Parcel p
        WHERE p.owner = :owner
          AND (p.status <> :claimed OR p.claimedAt > :claimedAfter)
        ORDER BY p.createdAt DESC
    """,
    )
    fun findAllByOwnerExcludingClaimedBefore(
        @Param("owner") owner: User,
        @Param("claimed") claimed: ParcelStatus,
        @Param("claimedAfter") claimedAfter: LocalDateTime,
    ): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByDelegateAndStatusNotOrderByCreatedAtDesc(delegate: User, status: ParcelStatus): List<Parcel>

    // 키오스크에서 이 사람이 가져갈 수 있는 택배: 본인 택배이거나 대리 수령인으로 지정된 도착 택배.
    @EntityGraph(attributePaths = ["owner", "delegate"])
    @Query(
        """
        select p from Parcel p
        where p.status = :status and (p.owner = :user or p.delegate = :user)
        order by p.arrivedAt asc, p.id asc
        """,
    )
    fun findAllByStatusAndClaimableBy(@Param("status") status: ParcelStatus, @Param("user") user: User): List<Parcel>

    @Query("select count(p) from Parcel p where p.status = :status and (p.owner = :user or p.delegate = :user)")
    fun countByStatusAndClaimableBy(@Param("status") status: ParcelStatus, @Param("user") user: User): Long

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByOrderByCreatedAtDesc(): List<Parcel>

    // 수령한 지 오래된 택배를 뺀 전체 택배 목록. claimedAt이 비어 있는 수령 택배는 비교가 참이 아니므로 빠진다.
    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    @Query(
        """
        SELECT p FROM Parcel p
        WHERE p.status <> :claimed
           OR p.claimedAt > :claimedAfter
        ORDER BY p.createdAt DESC
    """,
    )
    fun findAllExcludingClaimedBefore(
        @Param("claimed") claimed: ParcelStatus,
        @Param("claimedAfter") claimedAfter: LocalDateTime,
    ): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByStatusOrderByCreatedAtDesc(status: ParcelStatus): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    @Query(
        """
        SELECT p FROM Parcel p 
        WHERE p.status = :status 
          AND p.claimedAt >= :threeDaysAgo 
        ORDER BY p.createdAt DESC
    """,
    )
    fun findClaimedParcelsWithinThreeDays(
        @Param("status") status: ParcelStatus = ParcelStatus.CLAIMED,
        @Param("threeDaysAgo") threeDaysAgo: LocalDateTime,
    ): List<Parcel>

    /** 도착 스캔이 필요한 택배: 도착 전(PENDING)이거나, 택배사 배송 완료로 자동 도착했지만 아직 스캔하지 않은 택배 */
    @EntityGraph(attributePaths = ["owner"])
    @Query(
        """
        SELECT p FROM Parcel p
        WHERE p.status = :pending
           OR (p.status = :arrived AND p.arrivalSource = :carrier)
        ORDER BY p.createdAt ASC, p.id ASC
    """,
    )
    fun findAllAwaitingArrivalScan(
        @Param("pending") pending: ParcelStatus = ParcelStatus.PENDING,
        @Param("arrived") arrived: ParcelStatus = ParcelStatus.ARRIVED,
        @Param("carrier") carrier: ArrivalSource = ArrivalSource.CARRIER,
    ): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByStatusAndZoneIn(status: ParcelStatus, zones: List<Zone>): List<Parcel>

    @Query(
        """
        SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END
        FROM Parcel p
        WHERE p.invoiceNumber = :#{#invoiceNumber.value}
    """,
    )
    fun existsByInvoiceNumber(@Param("invoiceNumber") invoiceNumber: InvoiceNumber): Boolean

    @EntityGraph(attributePaths = ["owner"])
    fun findTop3ByStatusAndArrivedAtLessThanEqualOrderByArrivedAtAscIdAsc(
        status: ParcelStatus,
        arrivedAt: LocalDateTime,
    ): List<Parcel>

    @Query(
        """
        SELECT new com.example.taekbaewatshongserver.domain.parcel.repository.ZoneParcelCount(p.zone, COUNT(p))
        FROM Parcel p
        WHERE p.status = :status
          AND p.zone IS NOT NULL
        GROUP BY p.zone
    """,
    )
    fun countByStatusGroupByZone(@Param("status") status: ParcelStatus): List<ZoneParcelCount>

    fun findAllByStatusAndCreatedAtGreaterThanEqualOrderByIdAsc(status: ParcelStatus, createdAt: LocalDateTime): List<Parcel>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Parcel p where p.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): Parcel?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Parcel p where p.invoiceNumber = :#{#invoiceNumber.value}")
    fun findByInvoiceNumberForUpdate(@Param("invoiceNumber") invoiceNumber: InvoiceNumber): Parcel?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Parcel p where p.owner = :owner order by p.id asc")
    fun findAllByOwnerForUpdate(@Param("owner") owner: User): List<Parcel>

    // 아래 두 메서드만 운송장 번호를 문자열 그대로 다룬다. 정규화 이전에 저장된 값을 읽고 바꿔야 하는 InvoiceNumberBackfill 전용이다.
    @Query(
        """
        SELECT new com.example.taekbaewatshongserver.domain.parcel.repository.ParcelInvoiceNumber(p.id, p.invoiceNumber)
        FROM Parcel p
        ORDER BY p.id ASC
    """,
    )
    fun findAllInvoiceNumbers(): List<ParcelInvoiceNumber>

    // 서버 시작 시 정리에서 행마다 따로 커밋해, 한 행이 유니크 제약에 걸려도 나머지는 반영되게 한다.
    // 읽은 뒤 다른 요청이 번호를 바꿨으면 original이 달라 0건이 된다.
    @Transactional
    @Modifying
    @Query("update Parcel p set p.invoiceNumber = :normalized where p.id = :id and p.invoiceNumber = :original")
    fun replaceInvoiceNumber(
        @Param("id") id: Long,
        @Param("original") original: String,
        @Param("normalized") normalized: String,
    ): Int

    @Modifying(flushAutomatically = true)
    @Query("update Parcel p set p.delegate = null where p.delegate = :user")
    fun clearDelegate(@Param("user") user: User): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from Parcel p where p.owner = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
