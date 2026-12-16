package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.chat.repository.ChatBlockRepository
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelDelegateRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelDelegateCandidateListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.PageRequest
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/** 택배 주인이 택배마다 대리 수령인을 한 명 지정한다. 지정된 사람은 키오스크에서 자기 수령 QR로 그 택배를 가져갈 수 있다. */
@Service
@Transactional(readOnly = true)
class ParcelDelegateService(
    private val parcelRepository: ParcelRepository,
    private val userRepository: UserRepository,
    private val chatBlockRepository: ChatBlockRepository,
    private val eventPublisher: ApplicationEventPublisher,
) {

    fun searchCandidates(user: User, keyword: String): ParcelDelegateCandidateListResponse {
        val trimmed = keyword.trim()
        if (trimmed.length < MIN_KEYWORD_LENGTH) {
            throw ParcelException.InvalidKeyword()
        }

        val users = userRepository.searchParcelDelegates(
            userId = requireNotNull(user.id),
            roles = DELEGATE_ROLES,
            keyword = trimmed,
            pageable = PageRequest.of(0, MAX_CANDIDATES),
        )
        return ParcelDelegateCandidateListResponse.from(users)
    }

    fun getDelegatedParcels(user: User): ParcelListResponse {
        val now = LocalDateTime.now()
        val parcels = parcelRepository.findAllByDelegateAndStatusNotOrderByCreatedAtDesc(user, ParcelStatus.CLAIMED)
        return ParcelListResponse(parcels.map { ParcelResponse.from(it, now) })
    }

    @Transactional
    fun assign(user: User, parcelId: Long, request: ParcelDelegateRequest): ParcelResponse {
        val parcel = findOwnParcelForUpdate(user, parcelId)
        val delegate = userRepository.findById(request.userId).orElse(null)
        if (delegate == null || delegate.id == user.id || delegate.isWithdrawn || delegate.role !in DELEGATE_ROLES) {
            throw ParcelException.InvalidDelegate()
        }
        // 채팅에서 차단한 상대에게 지정 알림이 가지 않게 한다.
        if (chatBlockRepository.existsBetween(requireNotNull(user.id), request.userId)) {
            throw ParcelException.InvalidDelegate()
        }

        val previousDelegateId = parcel.delegate?.id
        parcel.changeDelegate(delegate)

        if (previousDelegateId != delegate.id) {
            eventPublisher.publishEvent(ParcelDelegatedEvent(parcel.id, requireNotNull(delegate.id)))
        }

        return ParcelResponse.from(parcel, LocalDateTime.now())
    }

    @Transactional
    fun revoke(user: User, parcelId: Long) {
        findOwnParcelForUpdate(user, parcelId).changeDelegate(null)
    }

    /** 대리 수령인이 부탁을 거절한다. */
    @Transactional
    fun decline(user: User, parcelId: Long) {
        val parcel = findParcelForUpdate(parcelId)
        if (parcel.delegate?.id != user.id) {
            throw AccessDeniedException("대리 수령인으로 지정된 본인만 거절할 수 있습니다.")
        }
        parcel.changeDelegate(null)
    }

    // 키오스크 수령과 겹쳐도 해제한 대리인이 가져가거나 수령한 택배의 대리인이 바뀌지 않도록 잠근다.
    private fun findOwnParcelForUpdate(user: User, parcelId: Long): Parcel {
        val parcel = findParcelForUpdate(parcelId)
        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인의 택배만 대리 수령인을 지정할 수 있습니다.")
        }
        return parcel
    }

    private fun findParcelForUpdate(parcelId: Long): Parcel = parcelRepository.findByIdForUpdate(parcelId)
        ?: throw ParcelException.NotFound("존재하지 않는 택배 ID입니다.")

    companion object {
        private val DELEGATE_ROLES = setOf(Role.STUDENT, Role.TEACHER)
        private const val MIN_KEYWORD_LENGTH = 2
        private const val MAX_CANDIDATES = 20
    }
}
