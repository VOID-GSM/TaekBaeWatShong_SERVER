package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelAliasUpdateRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/** 주인이 등록한 택배를 고치거나 지운다. 운송장 번호·택배사는 바꾸지 않고, 잘못 입력했으면 지우고 다시 등록한다. */
@Service
@Transactional(readOnly = true)
class ParcelEditService(
    private val parcelRepository: ParcelRepository,
) {

    // 같은 택배를 동시에 지우면 수정이 500 대신 404가 되도록 잠근다.
    @Transactional
    fun updateAlias(user: User, parcelId: Long, request: ParcelAliasUpdateRequest): ParcelResponse {
        val parcel = parcelRepository.findByIdForUpdate(parcelId)
            ?: throw ParcelException.NotFound("존재하지 않는 택배 ID입니다.")

        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인이 등록한 택배만 수정할 수 있습니다.")
        }

        parcel.changeAlias(request.alias.trim())

        return ParcelResponse.from(parcel, LocalDateTime.now())
    }
}
