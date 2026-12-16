package com.example.taekbaewatshongserver.domain.parcel.repository

import com.example.taekbaewatshongserver.domain.parcel.entity.ArrivalSource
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
import java.time.LocalDateTime
import java.util.Optional

interface ParcelRepository : JpaRepository<Parcel, Long> {

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    override fun findById(id: Long): Optional<Parcel>

    fun findByInvoiceNumber(invoiceNumber: String): Parcel?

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

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByDelegateAndStatusNotOrderByCreatedAtDesc(delegate: User, status: ParcelStatus): List<Parcel>

    @EntityGraph(attributePaths = ["owner", "claimedBy", "delegate"])
    fun findAllByOrderByCreatedAtDesc(): List<Parcel>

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

    fun existsByInvoiceNumber(invoiceNumber: String): Boolean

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
    @Query("select p from Parcel p where p.invoiceNumber = :invoiceNumber")
    fun findByInvoiceNumberForUpdate(@Param("invoiceNumber") invoiceNumber: String): Parcel?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Parcel p where p.owner = :owner order by p.id asc")
    fun findAllByOwnerForUpdate(@Param("owner") owner: User): List<Parcel>

    @Modifying(flushAutomatically = true)
    @Query("update Parcel p set p.delegate = null where p.delegate = :user")
    fun clearDelegate(@Param("user") user: User): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from Parcel p where p.owner = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
