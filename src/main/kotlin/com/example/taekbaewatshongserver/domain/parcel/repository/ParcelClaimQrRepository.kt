package com.example.taekbaewatshongserver.domain.parcel.repository

import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelClaimQr
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface ParcelClaimQrRepository : JpaRepository<ParcelClaimQr, Long> {

    @EntityGraph(attributePaths = ["user"])
    fun findByQrToken(qrToken: String): ParcelClaimQr?

    // 첫 발급이 동시에 와도 유니크 제약 충돌 없이 한 행으로 합친다.
    @Modifying
    @Query(
        value = """
            insert into parcel_claim_qrs (user_id, qr_token, expires_at)
            values (:userId, :qrToken, :expiresAt)
            on duplicate key update qr_token = :qrToken, expires_at = :expiresAt
        """,
        nativeQuery = true,
    )
    fun upsert(
        @Param("userId") userId: Long,
        @Param("qrToken") qrToken: String,
        @Param("expiresAt") expiresAt: LocalDateTime,
    ): Int

    /** 수령에 쓴 QR을 폐기한다. 같은 QR이 동시에 쓰이면 한쪽만 1을 받는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from ParcelClaimQr q where q.qrToken = :qrToken")
    fun consume(@Param("qrToken") qrToken: String): Int

    @Modifying(flushAutomatically = true)
    @Query("delete from ParcelClaimQr q where q.user = :user")
    fun deleteAllOf(@Param("user") user: User): Int
}
