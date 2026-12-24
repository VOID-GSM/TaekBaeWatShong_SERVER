package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.auth.repository.RefreshTokenRepository
import com.example.taekbaewatshongserver.domain.auth.service.AppleTokenService
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatBlockRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageReportRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.notification.repository.DeviceTokenRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.report.repository.ReportRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.UserException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyCollection
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserWithdrawalServiceTest {

    private val student = user(1L, "student@gsm.hs.kr", AuthProvider.DATAGSM, Role.STUDENT)
    private val admin = user(10L, "admin@gsm.hs.kr", AuthProvider.GOOGLE, Role.ADMIN)
    private val bootstrapAdmin = user(11L, "teamvoid0107@gmail.com", AuthProvider.GOOGLE, Role.ADMIN)
    private val otherAdmin = user(12L, "other-admin@gsm.hs.kr", AuthProvider.GOOGLE, Role.ADMIN)
    private val kiosk = user(13L, "kiosk@gsm.hs.kr", AuthProvider.LOCAL, Role.ADMIN, AdminType.KIOSK)

    private val userRepository = mock(UserRepository::class.java)
    private val parcelRepository = mock(ParcelRepository::class.java)
    private val parcelClaimQrRepository = mock(ParcelClaimQrRepository::class.java)
    private val notificationRepository = mock(NotificationRepository::class.java)
    private val notificationSettingRepository = mock(NotificationSettingRepository::class.java)
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val refreshTokenRepository = mock(RefreshTokenRepository::class.java)
    private val reportRepository = mock(ReportRepository::class.java)
    private val chatRoomRepository = mock(ChatRoomRepository::class.java)
    private val chatMessageRepository = mock(ChatMessageRepository::class.java)
    private val chatBlockRepository = mock(ChatBlockRepository::class.java)
    private val chatMessageReportRepository = mock(ChatMessageReportRepository::class.java)
    private val appleTokenService = mock(AppleTokenService::class.java)
    private val chatbotMessageRepository = mock(ChatbotMessageRepository::class.java)
    private val chatbotSessionRepository = mock(ChatbotSessionRepository::class.java)

    private val service = UserWithdrawalService(
        userRepository = userRepository,
        parcelRepository = parcelRepository,
        parcelClaimQrRepository = parcelClaimQrRepository,
        notificationRepository = notificationRepository,
        notificationSettingRepository = notificationSettingRepository,
        deviceTokenRepository = deviceTokenRepository,
        refreshTokenRepository = refreshTokenRepository,
        reportRepository = reportRepository,
        chatRoomRepository = chatRoomRepository,
        chatMessageRepository = chatMessageRepository,
        chatBlockRepository = chatBlockRepository,
        chatMessageReportRepository = chatMessageReportRepository,
        chatbotMessageRepository = chatbotMessageRepository,
        chatbotSessionRepository = chatbotSessionRepository,
        adminBootstrap = AdminBootstrap("teamvoid0107@gmail.com"),
        appleTokenService = appleTokenService,
    )

    private val deletingRepositories = arrayOf(
        parcelClaimQrRepository,
        notificationRepository,
        notificationSettingRepository,
        deviceTokenRepository,
        refreshTokenRepository,
        reportRepository,
        chatBlockRepository,
        chatbotMessageRepository,
        appleTokenService,
    )

    private fun user(id: Long, email: String, provider: AuthProvider, role: Role, adminType: AdminType? = null) = User(
        id = id,
        email = email,
        name = "사용자$id",
        provider = provider,
        providerId = "p-$id",
        role = role,
        adminType = adminType,
    )

    private fun parcel(owner: User, status: ParcelStatus) = Parcel(
        deliveryCompany = "CJ",
        invoiceNumber = InvoiceNumber.from("inv-${owner.id}-$status"),
        alias = "택배",
        owner = owner,
        status = status,
    )

    // 필터가 넘긴 객체와 트랜잭션 안에서 잠가 읽은 객체는 서로 다르다.
    private fun lockedCopyOf(user: User): User = user(requireNotNull(user.id), user.email, user.provider, user.role)
        .also { `when`(userRepository.findByIdForUpdate(requireNotNull(user.id))).thenReturn(it) }

    private fun lockedAdmins(vararg admins: User): List<User> = admins
        .map { user(requireNotNull(it.id), it.email, it.provider, it.role, it.adminType) }
        .also { `when`(userRepository.findAllActiveByRoleForUpdate(Role.ADMIN)).thenReturn(it) }

    private fun room(id: Long, user: User, partner: User): ChatRoom {
        val (low, high) = ChatRoom.orderPair(user, partner)
        return ChatRoom(id = id, type = ChatRoomType.CLIENT, participantLow = low, participantHigh = high)
    }

    // 잠가 읽은 채팅방과, 공유 잠금으로 다시 읽은 상대 계정(최신 상태)을 돌려준다.
    private fun lockedRooms(user: User, vararg partners: Pair<Long, User>): List<ChatRoom> {
        val rooms = partners.map { (roomId, partner) -> room(roomId, user, partner) }
        val roomIds = rooms.map { it.id }
        `when`(chatRoomRepository.findIdsByParticipantId(requireNotNull(user.id))).thenReturn(roomIds)
        `when`(chatRoomRepository.findAllByIdInForUpdate(roomIds)).thenReturn(rooms)
        `when`(userRepository.findAllByIdInForShare(partners.map { requireNotNull(it.second.id) }.toSet()))
            .thenReturn(partners.map { it.second })
        return rooms
    }

    @Test
    fun `탈퇴하면 본인 행을 잠그고 택배를 잠가 확인한 뒤 본인 기록을 지우고 잠근 계정을 익명화한다`() {
        val locked = lockedCopyOf(student)
        `when`(parcelRepository.findAllByOwnerForUpdate(locked)).thenReturn(listOf(parcel(locked, ParcelStatus.PENDING)))

        `when`(chatbotSessionRepository.findIdsByUser(student)).thenReturn(listOf(7L))

        service.withdraw(student)

        val order = inOrder(*deletingRepositories, parcelRepository, userRepository, chatbotSessionRepository)
        // 챗봇 연계와 같은 순서(상담 → users)로 잠근다.
        order.verify(chatbotSessionRepository).findAllByIdInForUpdate(listOf(7L))
        order.verify(userRepository).findByIdForUpdate(1L)
        order.verify(parcelRepository).findAllByOwnerForUpdate(locked)
        order.verify(refreshTokenRepository).deleteAllOf(locked)
        order.verify(deviceTokenRepository).deleteAllOf(locked)
        order.verify(notificationSettingRepository).deleteAllOf(locked)
        order.verify(notificationRepository).deleteAllOf(locked)
        order.verify(reportRepository).deleteAllOf(locked)
        order.verify(parcelRepository).deleteAllOf(locked)
        order.verify(chatBlockRepository).deleteAllOf(locked)
        order.verify(chatbotMessageRepository).deleteAllOf(locked)
        order.verify(chatbotSessionRepository).deleteAllOf(locked)
        // Apple로 로그인한 적이 없는 계정이어도 확인은 한다(같은 이메일의 Google 관리자가 Apple로 로그인했을 수 있다).
        order.verify(appleTokenService).requestRevoke(locked)
        assertTrue(locked.isWithdrawn)
        assertEquals("탈퇴한 사용자", locked.name)
        assertFalse(student.isWithdrawn)
        verify(userRepository, never()).findAllActiveByRoleForUpdate(Role.ADMIN)
        verify(userRepository, never()).deleteById(1L)
    }

    @Test
    fun `잠가 읽은 택배 중 도착했지만 찾아가지 않은 택배가 있으면 탈퇴할 수 없다`() {
        val locked = lockedCopyOf(student)
        `when`(parcelRepository.findAllByOwnerForUpdate(locked)).thenReturn(
            listOf(parcel(locked, ParcelStatus.PENDING), parcel(locked, ParcelStatus.ARRIVED)),
        )

        assertFailsWith<UserException.HasArrivedParcel> { service.withdraw(student) }

        verifyNoInteractions(*deletingRepositories)
        verify(parcelRepository, never()).deleteAllOf(locked)
        assertFalse(locked.isWithdrawn)
    }

    @Test
    fun `이미 탈퇴 처리된 계정이면 찾을 수 없다`() {
        lockedCopyOf(student).withdraw(LocalDateTime.now())

        assertFailsWith<UserException.NotFound> { service.withdraw(student) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `탈퇴하지 않은 다른 관리자가 없으면 마지막 관리자는 탈퇴할 수 없다`() {
        lockedAdmins(admin)

        assertFailsWith<UserException.LastAdmin> { service.withdraw(admin) }

        verifyNoInteractions(*deletingRepositories)
        verify(userRepository, never()).findByIdForUpdate(10L)
    }

    @Test
    fun `남은 관리자가 키오스크 계정뿐이면 마지막 관리자는 탈퇴할 수 없다`() {
        lockedAdmins(admin, kiosk)

        assertFailsWith<UserException.LastAdmin> { service.withdraw(admin) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `키오스크 계정은 다른 관리자가 없어도 탈퇴할 수 있다`() {
        val (lockedKiosk) = lockedAdmins(kiosk)

        service.withdraw(kiosk)

        assertTrue(lockedKiosk.isWithdrawn)
    }

    @Test
    fun `다른 관리자가 있으면 관리자도 탈퇴할 수 있고 잠근 관리자 행을 익명화한다`() {
        val (lockedAdmin, lockedOther) = lockedAdmins(admin, otherAdmin)

        service.withdraw(admin)

        assertTrue(lockedAdmin.isWithdrawn)
        assertFalse(lockedOther.isWithdrawn)
        verify(parcelRepository).deleteAllOf(lockedAdmin)
        // 관리자는 본인 행을 따로 먼저 잠그지 않는다(교차 잠금 방지).
        verify(userRepository, never()).findByIdForUpdate(10L)
    }

    @Test
    fun `잠근 활성 관리자 목록에 본인이 없으면 이미 탈퇴한 계정으로 보고 찾을 수 없다`() {
        lockedAdmins(otherAdmin)
        lockedCopyOf(admin).withdraw(LocalDateTime.now())

        assertFailsWith<UserException.NotFound> { service.withdraw(admin) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `요청 사이에 관리자로 승격된 계정은 관리자 기준으로 판정한다`() {
        lockedCopyOf(student).role = Role.ADMIN
        lockedAdmins(user(1L, "student@gsm.hs.kr", AuthProvider.DATAGSM, Role.ADMIN))

        assertFailsWith<UserException.LastAdmin> { service.withdraw(student) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `초대 코드를 발급하는 첫 관리자 계정은 다른 관리자가 있어도 탈퇴할 수 없다`() {
        lockedAdmins(admin, bootstrapAdmin)

        assertFailsWith<UserException.InviteCodeIssuer> { service.withdraw(bootstrapAdmin) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `상대가 이미 탈퇴한 채팅방만 신고 연결을 끊고 메시지와 함께 지우며 상대가 활성인 방은 남긴다`() {
        val activePartner = user(2L, "active@gsm.hs.kr", AuthProvider.DATAGSM, Role.TEACHER)
        val withdrawnPartner = user(3L, "withdrawn@gsm.hs.kr", AuthProvider.DATAGSM, Role.TEACHER)
            .also { it.withdraw(LocalDateTime.now()) }
        lockedRooms(student, 100L to activePartner, 101L to withdrawnPartner)
        val locked = lockedCopyOf(student)

        `when`(chatbotSessionRepository.findIdsByUser(student)).thenReturn(listOf(7L))

        service.withdraw(student)

        val order = inOrder(chatbotSessionRepository, chatRoomRepository, userRepository, reportRepository, chatMessageReportRepository, chatMessageRepository)
        order.verify(chatbotSessionRepository).findAllByIdInForUpdate(listOf(7L))
        // 같은 방의 동시 탈퇴를 직렬화하려고 채팅방을 users 행보다 먼저 잠근다.
        order.verify(chatRoomRepository).findAllByIdInForUpdate(listOf(100L, 101L))
        order.verify(userRepository).findByIdForUpdate(1L)
        order.verify(userRepository).findAllByIdInForShare(setOf(2L, 3L))
        order.verify(reportRepository).unlinkChatRooms(setOf(101L))
        order.verify(chatMessageReportRepository).deleteAllByRoomIdIn(setOf(101L))
        order.verify(chatMessageRepository).deleteAllByRoomIdIn(setOf(101L))
        order.verify(chatRoomRepository).deleteAllByIdIn(setOf(101L))
        assertTrue(locked.isWithdrawn)
    }

    @Test
    fun `모든 채팅방의 상대가 활성이면 채팅방과 메시지를 지우지 않는다`() {
        val activePartner = user(2L, "active@gsm.hs.kr", AuthProvider.DATAGSM, Role.TEACHER)
        lockedRooms(student, 100L to activePartner)
        lockedCopyOf(student)

        service.withdraw(student)

        verify(chatRoomRepository, never()).deleteAllByIdIn(anyCollection())
        verify(chatMessageRepository, never()).deleteAllByRoomIdIn(anyCollection())
        verify(reportRepository, never()).unlinkChatRooms(anyCollection())
    }

    @Test
    fun `채팅방이 없으면 채팅방을 잠그거나 상대를 읽지 않는다`() {
        lockedCopyOf(student)

        service.withdraw(student)

        verify(chatRoomRepository, never()).findAllByIdInForUpdate(anyCollection())
        verify(userRepository, never()).findAllByIdInForShare(anyCollection())
    }

    @Test
    fun `탈퇴가 막히면 채팅방은 잠그기만 하고 지우지 않는다`() {
        val withdrawnPartner = user(3L, "withdrawn@gsm.hs.kr", AuthProvider.DATAGSM, Role.TEACHER)
            .also { it.withdraw(LocalDateTime.now()) }
        lockedRooms(student, 101L to withdrawnPartner)
        val locked = lockedCopyOf(student)
        `when`(parcelRepository.findAllByOwnerForUpdate(locked)).thenReturn(listOf(parcel(locked, ParcelStatus.ARRIVED)))

        assertFailsWith<UserException.HasArrivedParcel> { service.withdraw(student) }

        verifyNoInteractions(chatMessageRepository)
        verify(chatRoomRepository, never()).deleteAllByIdIn(anyCollection())
    }
}
