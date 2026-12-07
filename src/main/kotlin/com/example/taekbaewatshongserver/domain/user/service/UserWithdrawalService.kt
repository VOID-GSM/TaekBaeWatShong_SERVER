package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.admin.repository.AdminInviteCodeRepository
import com.example.taekbaewatshongserver.domain.admin.repository.AdminInviteCodeUsageRepository
import com.example.taekbaewatshongserver.domain.auth.repository.RefreshTokenRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.driver.repository.DriverScanLogRepository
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

/**
 * 회원 탈퇴. 약관의 보유 기간("회원 탈퇴 시까지")에 따라 계정과 이 계정에 딸린 기록을 모두 지운다.
 * 탈퇴 뒤에는 JwtAuthenticationFilter가 사용자를 찾지 못해 남은 액세스 토큰이 401이 되고, 같은 소셜 계정으로 다시 로그인하면 새 계정이 만들어진다.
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
    private val chatMessageRepository: ChatMessageRepository,
    private val chatRoomRepository: ChatRoomRepository,
    private val driverScanLogRepository: DriverScanLogRepository,
    private val adminInviteCodeUsageRepository: AdminInviteCodeUsageRepository,
    private val adminInviteCodeRepository: AdminInviteCodeRepository,
    private val adminBootstrap: AdminBootstrap,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun withdraw(user: User) {
        val userId = user.id!!
        requireWithdrawable(user, userId)

        // 외래 키를 거스르지 않도록 참조하는 쪽부터 지운다.
        refreshTokenRepository.deleteAllOf(user)
        deviceTokenRepository.deleteAllOf(user)
        notificationSettingRepository.deleteAllOf(user)
        notificationRepository.deleteAllOf(user)
        reportRepository.unlinkChatRoomsOf(user)
        reportRepository.deleteAllOf(user)
        chatMessageRepository.deleteAllInRoomsOf(user)
        chatRoomRepository.deleteAllOf(user)
        driverScanLogRepository.deleteAllOf(user)
        adminInviteCodeUsageRepository.deleteAllOf(user)
        adminInviteCodeRepository.deleteAllOf(user)
        parcelRepository.deleteAllOf(user)
        userRepository.deleteById(userId)

        log.info("[회원 탈퇴] userId: {} | role: {}", userId, user.role)
    }

    private fun requireWithdrawable(user: User, userId: Long) {
        if (user.role == Role.ADMIN) {
            // 초대 코드는 첫 관리자만 발급할 수 있고, 부트스트랩은 관리자가 0명일 때만 열리므로 이 계정이 빠지면 새 관리자를 들일 길이 없다.
            if (user.provider != AuthProvider.LOCAL && adminBootstrap.isBootstrapEmail(user.email)) {
                throw UserException.InviteCodeIssuer()
            }
            if (!userRepository.existsByRoleAndIdNot(Role.ADMIN, userId)) {
                throw UserException.LastAdmin()
            }
        }
        // 학교에 실물로 보관 중인 택배의 주인 정보가 사라지지 않도록 막는다.
        if (parcelRepository.existsByOwnerAndStatus(user, ParcelStatus.ARRIVED)) {
            throw UserException.HasArrivedParcel()
        }
    }
}
