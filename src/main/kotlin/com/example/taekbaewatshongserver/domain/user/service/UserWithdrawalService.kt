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

    /**
     * 탈퇴 판정과 삭제가 같은 최신 상태를 보도록 users 행과 본인 택배 행을 FOR UPDATE로 잠근 뒤 진행한다.
     * 일반 SELECT는 트랜잭션 스냅샷을 읽어 그 사이 커밋된 관리자 탈퇴·택배 도착을 놓칠 수 있다.
     */
    @Transactional
    fun withdraw(user: User) {
        val locked = lockWithdrawingUser(user)
        // 학교에 실물로 보관 중인 택배의 주인 정보가 사라지지 않도록 막는다. 잠근 행이라 방금 도착 처리된 택배도 보인다.
        if (parcelRepository.findAllByOwnerForUpdate(locked).any { it.status == ParcelStatus.ARRIVED }) {
            throw UserException.HasArrivedParcel()
        }

        // 외래 키를 거스르지 않도록 택배를 가리키는 알림·신고를 택배보다 먼저 지운다.
        refreshTokenRepository.deleteAllOf(locked)
        deviceTokenRepository.deleteAllOf(locked)
        notificationSettingRepository.deleteAllOf(locked)
        notificationRepository.deleteAllOf(locked)
        reportRepository.deleteAllOf(locked)
        parcelRepository.deleteAllOf(locked)

        locked.withdraw(LocalDateTime.now())

        log.info("[회원 탈퇴] userId: {} | role: {}", locked.id, locked.role)
    }

    /**
     * 탈퇴할 계정 행을 잠가 반환한다. 필터가 넘긴 user는 트랜잭션 밖에서 읽은 객체라, 잠근 행(영속 상태)으로 판정·익명화한다.
     *
     * 관리자는 본인 행만 먼저 잠그면 두 관리자가 각자 자기 행을 쥔 채 서로의 행을 기다려 교착된다.
     * 그래서 활성 관리자 행 전체를 id 순서로 한 번에 잠그고, 그 잠근 결과로 다른 활성 관리자가 남는지 판단한다.
     */
    private fun lockWithdrawingUser(user: User): User {
        val userId = requireNotNull(user.id)
        if (user.role != Role.ADMIN) {
            val locked = lockActive(userId)
            // 요청 사이에 관리자로 승격됐다면 관리자 기준으로 다시 판정한다.
            if (locked.role != Role.ADMIN) return locked
        }
        val activeAdmins = userRepository.findAllActiveByRoleForUpdate(Role.ADMIN)
        // 목록에 없으면 이미 탈퇴했거나(NotFound) 관리자가 아니게 된 계정이라 일반 계정으로 처리한다.
        val locked = activeAdmins.firstOrNull { it.id == userId } ?: return lockActive(userId)
        // 초대 코드는 첫 관리자만 발급할 수 있고, 부트스트랩은 관리자가 0명일 때만 열리므로 이 계정이 빠지면 새 관리자를 들일 길이 없다.
        if (locked.provider != AuthProvider.LOCAL && adminBootstrap.isBootstrapEmail(locked.email)) {
            throw UserException.InviteCodeIssuer()
        }
        if (activeAdmins.none { it.id != userId }) {
            throw UserException.LastAdmin()
        }
        return locked
    }

    private fun lockActive(userId: Long): User {
        val locked = userRepository.findByIdForUpdate(userId) ?: throw UserException.NotFound()
        if (locked.isWithdrawn) throw UserException.NotFound()
        return locked
    }
}
