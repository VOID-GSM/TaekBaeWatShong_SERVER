package com.example.taekbaewatshongserver.domain.parcel.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.*
import java.time.LocalDateTime

/** 키오스크에서 누가 택배를 가져가는지 확인하는 개인 QR. 사용자마다 하나뿐이고, 만료되거나 다시 발급하면 이전 QR은 쓸 수 없다. */
@Entity
@Table(name = "parcel_claim_qrs")
class ParcelClaimQr(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    val user: User,

    @Column(nullable = false, unique = true)
    val qrToken: String,

    @Column(nullable = false)
    val expiresAt: LocalDateTime,
) {
    fun isExpired(now: LocalDateTime): Boolean = !expiresAt.isAfter(now)
}
