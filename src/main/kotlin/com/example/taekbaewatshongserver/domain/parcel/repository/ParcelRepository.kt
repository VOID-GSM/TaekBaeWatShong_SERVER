package com.example.taekbaewatshongserver.domain.parcel.repository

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

    @EntityGraph(attributePaths = ["owner"])
    override fun findById(id: Long): Optional<Parcel>

    fun findByInvoiceNumber(invoiceNumber: String): Parcel?

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByOwnerOrderByCreatedAtDesc(owner: User): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByOwnerAndStatusOrderByCreatedAtDesc(owner: User, status: ParcelStatus): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByOwnerAndStatusAndClaimedAtGreaterThanEqualOrderByCreatedAtDesc(
        owner: User,
        status: ParcelStatus,
        claimedAt: LocalDateTime,
    ): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByOrderByCreatedAtDesc(): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
    fun findAllByStatusOrderByCreatedAtDesc(status: ParcelStatus): List<Parcel>

    @EntityGraph(attributePaths = ["owner"])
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
    @Query("delete from Parcel p where p.owner = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
