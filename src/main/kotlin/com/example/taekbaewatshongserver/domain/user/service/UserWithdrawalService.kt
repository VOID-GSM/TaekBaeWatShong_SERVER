package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.auth.repository.RefreshTokenRepository
import com.example.taekbaewatshongserver.domain.auth.service.AppleTokenService
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.repository.ChatBlockRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageReportRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.notification.repository.DeviceTokenRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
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
 * 본인만 쓰는 기록(택배, 수령 QR, 알림, 알림 설정, 디바이스 토큰, refresh token, 분실 신고, 채팅 차단, 챗봇 상담)은 지운다.
 * 남의 택배에 대리 수령인으로 지정된 것은 해제한다.
 * 탈퇴자가 담당자로 연결된 남의 챗봇 상담은 그 학생의 기록이라 남긴다.
 * 본인이 한 채팅 신고는 운영 기록으로 남긴다.
 * 채팅방·메시지는 상대의 대화 기록이라 상대가 탈퇴할 때까지 남기고, 상대가 이미 탈퇴한 방은 메시지와 함께 지운다.
 * 운영 기록(남의 택배를 대신 수령한 기록, 택배기사 QR 스캔, 초대 코드 발급·사용)은 남기고, 계정 행의 개인정보를 지워 "탈퇴한 사용자"로 익명화한다.
 * Apple 로그인 계정은 저장해 둔 Apple 토큰을 커밋 뒤 Apple에 폐기 요청한다([AppleTokenService.requestRevoke]). 폐기가 끝나야 토큰 행이 지워진다.
 */
@Service
@Transactional(readOnly = true)
class UserWithdrawalService(
    private val userRepository: UserRepository,
    private val parcelRepository: ParcelRepository,
    private val parcelClaimQrRepository: ParcelClaimQrRepository,
    private val notificationRepository: NotificationRepository,
    private val notificationSettingRepository: NotificationSettingRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val reportRepository: ReportRepository,
    private val chatRoomRepository: ChatRoomRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val chatBlockRepository: ChatBlockRepository,
    private val chatMessageReportRepository: ChatMessageReportRepository,
    private val chatbotMessageRepository: ChatbotMessageRepository,
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val adminBootstrap: AdminBootstrap,
    private val appleTokenService: AppleTokenService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 탈퇴 판정과 삭제가 같은 최신 상태를 보도록 users 행과 본인 택배 행을 FOR UPDATE로 잠근 뒤 진행한다.
     * 일반 SELECT는 트랜잭션 스냅샷을 읽어 그 사이 커밋된 관리자 탈퇴·택배 도착을 놓칠 수 있다.
     *
     * 잠금 순서는 챗봇 상담 → 채팅방 → users다. 챗봇 연계가 상담을 잠근 채 별도 트랜잭션으로 채팅방을 만들며 users를 확인하므로,
     * users를 먼저 잠그면 서로 기다리는데 두 커넥션에 걸쳐 있어 MySQL이 교착으로 감지하지 못한다.
     *
     * 채팅방은 users 행보다 먼저 잠근다. 같은 방의 두 참여자가 동시에 탈퇴하면 나중 트랜잭션이 방 잠금에서 기다렸다가
     * 먼저 탈퇴한 쪽이 커밋된 뒤 진행하므로, 서로 "상대가 아직 활성"으로 보고 둘 다 방을 남기는 일이 없다.
     */
    @Transactional
    fun withdraw(user: User) {
        lockChatbotSessions(user)
        val rooms = lockChatRooms(user)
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
        parcelClaimQrRepository.deleteAllOf(locked)
        parcelRepository.clearDelegate(locked)
        chatBlockRepository.deleteAllOf(locked)
        // 외래 키를 거스르지 않도록 챗봇 메시지를 상담보다 먼저 지운다.
        chatbotMessageRepository.deleteAllOf(locked)
        chatbotSessionRepository.deleteAllOf(locked)
        deleteChatRoomsWithWithdrawnPartner(rooms, locked)

        // 같은 이메일의 Google 관리자가 Apple로 로그인해도 토큰이 남으므로 provider와 상관없이 확인한다.
        // Apple 폐기 호출은 커밋 뒤 트랜잭션 밖에서 한다. 여기서는 폐기 대기로 표시만 하고, 호출이 실패해도 탈퇴는 끝난다.
        appleTokenService.requestRevoke(locked)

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
        // 키오스크 계정은 관리자 API를 쓸 수 없으므로, 키오스크만 남으면 관리자가 없는 것과 같다. 키오스크 자신은 이 검사 대상이 아니다.
        if (!locked.isKiosk && activeAdmins.none { it.id != userId && !it.isKiosk }) {
            throw UserException.LastAdmin()
        }
        return locked
    }

    private fun lockChatbotSessions(user: User) {
        val sessionIds = chatbotSessionRepository.findIdsByUser(user)
        if (sessionIds.isNotEmpty()) {
            chatbotSessionRepository.findAllByIdInForUpdate(sessionIds)
        }
    }

    private fun lockChatRooms(user: User): List<ChatRoom> {
        val roomIds = chatRoomRepository.findIdsByParticipantId(requireNotNull(user.id))
        if (roomIds.isEmpty()) return emptyList()
        return chatRoomRepository.findAllByIdInForUpdate(roomIds)
    }

    /**
     * 상대가 이미 탈퇴한 채팅방은 남길 상대가 없으므로 메시지와 함께 지운다. 상대가 활성이면 상대의 대화 기록으로 남긴다.
     *
     * 상대의 탈퇴 여부는 공유 잠금으로 최신 커밋 상태를 읽는다. 관리자 행을 먼저 잠근 뒤에 읽어야
     * 관리자끼리 서로 상대 행을 쥔 채 기다리지 않는다.
     */
    private fun deleteChatRoomsWithWithdrawnPartner(rooms: List<ChatRoom>, locked: User) {
        if (rooms.isEmpty()) return
        val partnerIdByRoomId = rooms.associate { it.id to requireNotNull(it.partnerOf(locked).id) }
        val withdrawnPartnerIds = userRepository.findAllByIdInForShare(partnerIdByRoomId.values.toSet())
            .filter { it.isWithdrawn }
            .mapNotNull { it.id }
            .toSet()
        val roomIds = partnerIdByRoomId.filterValues { it in withdrawnPartnerIds }.keys
        if (roomIds.isEmpty()) return

        // 외래 키를 거스르지 않도록 채팅방을 가리키는 분실 신고 연결, 메시지 신고, 메시지를 방보다 먼저 정리한다.
        reportRepository.unlinkChatRooms(roomIds)
        chatMessageReportRepository.deleteAllByRoomIdIn(roomIds)
        chatMessageRepository.deleteAllByRoomIdIn(roomIds)
        chatRoomRepository.deleteAllByIdIn(roomIds)
        log.info("[회원 탈퇴] 상대도 탈퇴한 채팅방 삭제 | userId: {} | roomIds: {}", locked.id, roomIds)
    }

    private fun lockActive(userId: Long): User {
        val locked = userRepository.findByIdForUpdate(userId) ?: throw UserException.NotFound()
        if (locked.isWithdrawn) throw UserException.NotFound()
        return locked
    }
}
