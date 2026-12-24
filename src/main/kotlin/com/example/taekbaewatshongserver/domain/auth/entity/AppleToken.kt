package com.example.taekbaewatshongserver.domain.auth.entity

import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.LocalDateTime

/**
 * 탈퇴 때 Apple에 폐기(revoke)를 요청하려고 저장하는 Apple refresh token. 계정당 하나이며 로그인할 때마다 새 토큰으로 바꾼다.
 *
 * 탈퇴하면 바로 지우지 않고 [revokeRequestedAt]을 남긴다. Apple 호출이 성공해야 행을 지우고, 실패하면 남겨 두었다가 다시 시도한다.
 */
@Entity
@Table(
    name = "apple_tokens",
    indexes = [Index(name = "idx_apple_tokens_revoke_requested_at", columnList = "revoke_requested_at")],
)
class AppleToken(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long = 0L,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    val user: User,

    // AppleTokenCipher로 암호화한 값. 평문은 저장하지 않는다.
    @Column(nullable = false, length = 1024)
    var encryptedRefreshToken: String,

    @Column(nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now(),

    @Column
    var revokeRequestedAt: LocalDateTime? = null,

    @Column(nullable = false)
    var revokeAttempts: Int = 0,

    @Column(nullable = false, updatable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) {
    val isRevokeRequested: Boolean
        get() = revokeRequestedAt != null

    fun replaceToken(encryptedRefreshToken: String, now: LocalDateTime) {
        this.encryptedRefreshToken = encryptedRefreshToken
        this.updatedAt = now
    }

    fun requestRevoke(now: LocalDateTime) {
        this.revokeRequestedAt = now
    }

    fun recordRevokeFailure() {
        this.revokeAttempts += 1
    }
}
