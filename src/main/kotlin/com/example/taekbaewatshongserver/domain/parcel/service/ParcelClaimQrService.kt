package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelClaimQrResponse
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

@Service
@Transactional(readOnly = true)
class ParcelClaimQrService(
    private val parcelClaimQrRepository: ParcelClaimQrRepository,
) {

    @Transactional
    fun issue(user: User): ParcelClaimQrResponse {
        val qrToken = UUID.randomUUID().toString()
        parcelClaimQrRepository.upsert(requireNotNull(user.id), qrToken, LocalDateTime.now().plus(VALIDITY))
        return ParcelClaimQrResponse.of(qrToken, VALIDITY)
    }

    companion object {
        val VALIDITY: Duration = Duration.ofMinutes(5)
    }
}
