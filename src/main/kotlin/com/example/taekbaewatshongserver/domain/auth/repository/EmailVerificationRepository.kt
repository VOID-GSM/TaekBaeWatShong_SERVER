package com.example.taekbaewatshongserver.domain.auth.repository

import com.example.taekbaewatshongserver.domain.auth.entity.EmailVerification
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface EmailVerificationRepository : JpaRepository<EmailVerification, Long> {

    // 동시에 들어온 확인 요청이 실패 횟수를 서로 덮어쓰지 않게 행을 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from EmailVerification v where v.email = :email")
    fun findByEmailForUpdate(@Param("email") email: String): EmailVerification?
}
