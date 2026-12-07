package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.auth.repository.RefreshTokenRepository
import com.example.taekbaewatshongserver.domain.notification.repository.DeviceTokenRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.UserException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 회원 탈퇴.
 *
 * 본인만 쓰는 기록(택배, 알림, 알림 설정, 디바이스 토큰, refresh token, 분실 신고)은 지운다.
 * 상대가 있는 기록(채팅방·메시지)과 운영 기록(택배기사 QR 스캔, 초대 코드 발급·사용)은 남기고,
 * 계정 행의 개인정보를 지워 "탈퇴한 사용자"로 익명화한다.
 */
@Service
@Transactional(readOnly = true)
class UserWithdrawalService(
    private val userRepository: UserRepository,
    private val parcelRepository: ParcelRepository,
    private val notificationRepository: NotificationRepository,
    private val notificationSettingRepository: NotificationSettingRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val reportRepository: ReportRepository,
    private val adminBootstrap: AdminBootstrap,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun withdraw(user: User) {
        val userId = user.id!!
        requireWithdrawable(user, userId)

        // 외래 키를 거스르지 않도록 택배를 가리키는 알림·신고를 택배보다 먼저 지운다.
        refreshTokenRepository.deleteAllOf(user)
        deviceTokenRepository.deleteAllOf(user)
        notificationSettingRepository.deleteAllOf(user)
        notificationRepository.deleteAllOf(user)
        reportRepository.deleteAllOf(user)
        parcelRepository.deleteAllOf(user)

        // 필터가 읽어 온 user는 트랜잭션 밖에서 읽은 객체라, 변경 감지가 되도록 다시 읽어 익명화한다.
        val managed = userRepository.findById(userId).orElseThrow { UserException.NotFound() }
        managed.withdraw(LocalDateTime.now())

        log.info("[회원 탈퇴] userId: {} | role: {}", userId, managed.role)
    }

    private fun requireWithdrawable(user: User, userId: Long) {
        if (user.role == Role.ADMIN) {
            // 초대 코드는 첫 관리자만 발급할 수 있고, 부트스트랩은 관리자가 0명일 때만 열리므로 이 계정이 빠지면 새 관리자를 들일 길이 없다.
            if (user.provider != AuthProvider.LOCAL && adminBootstrap.isBootstrapEmail(user.email)) {
                throw UserException.InviteCodeIssuer()
            }
            if (!userRepository.existsByRoleAndIdNotAndWithdrawnAtIsNull(Role.ADMIN, userId)) {
                throw UserException.LastAdmin()
            }
        }
        // 학교에 실물로 보관 중인 택배의 주인 정보가 사라지지 않도록 막는다.
        if (parcelRepository.existsByOwnerAndStatus(user, ParcelStatus.ARRIVED)) {
            throw UserException.HasArrivedParcel()
        }
    }
}
