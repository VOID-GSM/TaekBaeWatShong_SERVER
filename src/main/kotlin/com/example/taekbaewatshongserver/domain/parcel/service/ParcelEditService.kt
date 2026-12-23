package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelAliasUpdateRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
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
    private val notificationRepository: NotificationRepository,
    private val reportRepository: ReportRepository,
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

    /**
     * 잘못 등록한 택배를 지워 실제 주인이 같은 운송장 번호로 다시 등록할 수 있게 한다.
     * 자동 배송 조회·도착 스캔과 겹쳐 방금 도착한 택배를 지우지 않도록, 잠근 뒤 상태를 확인한다.
     */
    @Transactional
    fun deleteParcel(user: User, parcelId: Long) {
        val parcel = parcelRepository.findByIdForUpdate(parcelId)
            ?: throw ParcelException.NotFound("존재하지 않는 택배 ID입니다.")

        if (parcel.owner.id != user.id) {
            throw AccessDeniedException("본인이 등록한 택배만 삭제할 수 있습니다.")
        }
        parcel.checkDeletable()
        if (reportRepository.existsByParcel(parcel)) {
            throw ParcelException.InvalidStatus("분실 신고가 접수된 택배는 삭제할 수 없습니다.")
        }

        // 등록·도착 알림, 재알림 단계, 대리 수령인 지정 알림이 택배를 가리키므로 먼저 지워야 외래 키에 걸리지 않는다.
        notificationRepository.deleteAllByParcel(parcel)
        parcelRepository.delete(parcel)
    }
}
