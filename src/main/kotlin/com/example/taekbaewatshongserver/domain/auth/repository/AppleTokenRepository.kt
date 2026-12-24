package com.example.taekbaewatshongserver.domain.auth.repository

import com.example.taekbaewatshongserver.domain.auth.entity.AppleToken
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.jpa.repository.JpaRepository

interface AppleTokenRepository : JpaRepository<AppleToken, Long> {

    fun findByUser(user: User): AppleToken?

    fun findAllByRevokeRequestedAtIsNotNullAndRevokeAttemptsLessThanOrderByIdAsc(maxAttempts: Int): List<AppleToken>
}
