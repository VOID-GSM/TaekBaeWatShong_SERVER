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
import org.junit.jupiter.api.Test
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import kotlin.test.assertFailsWith

class UserWithdrawalServiceTest {

    private val student = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val admin = User(id = 10L, email = "admin@gsm.hs.kr", name = "관리자", provider = AuthProvider.GOOGLE, role = Role.ADMIN)
    private val bootstrapAdmin = User(id = 11L, email = "teamvoid0107@gmail.com", name = "VOID", provider = AuthProvider.GOOGLE, role = Role.ADMIN)

    private val userRepository = mock(UserRepository::class.java)
    private val parcelRepository = mock(ParcelRepository::class.java)
    private val notificationRepository = mock(NotificationRepository::class.java)
    private val notificationSettingRepository = mock(NotificationSettingRepository::class.java)
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val refreshTokenRepository = mock(RefreshTokenRepository::class.java)
    private val reportRepository = mock(ReportRepository::class.java)
    private val chatMessageRepository = mock(ChatMessageRepository::class.java)
    private val chatRoomRepository = mock(ChatRoomRepository::class.java)
    private val driverScanLogRepository = mock(DriverScanLogRepository::class.java)
    private val adminInviteCodeUsageRepository = mock(AdminInviteCodeUsageRepository::class.java)
    private val adminInviteCodeRepository = mock(AdminInviteCodeRepository::class.java)

    private val service = UserWithdrawalService(
        userRepository = userRepository,
        parcelRepository = parcelRepository,
        notificationRepository = notificationRepository,
        notificationSettingRepository = notificationSettingRepository,
        deviceTokenRepository = deviceTokenRepository,
        refreshTokenRepository = refreshTokenRepository,
        reportRepository = reportRepository,
        chatMessageRepository = chatMessageRepository,
        chatRoomRepository = chatRoomRepository,
        driverScanLogRepository = driverScanLogRepository,
        adminInviteCodeUsageRepository = adminInviteCodeUsageRepository,
        adminInviteCodeRepository = adminInviteCodeRepository,
        adminBootstrap = AdminBootstrap("teamvoid0107@gmail.com"),
    )

    private val deletingRepositories = arrayOf(
        notificationRepository,
        notificationSettingRepository,
        deviceTokenRepository,
        refreshTokenRepository,
        reportRepository,
        chatMessageRepository,
        chatRoomRepository,
        driverScanLogRepository,
        adminInviteCodeUsageRepository,
        adminInviteCodeRepository,
    )

    @Test
    fun `탈퇴하면 참조하는 기록을 먼저 지우고 마지막에 계정을 지운다`() {
        service.withdraw(student)

        val order = inOrder(*deletingRepositories, parcelRepository, userRepository)
        order.verify(refreshTokenRepository).deleteAllOf(student)
        order.verify(deviceTokenRepository).deleteAllOf(student)
        order.verify(notificationSettingRepository).deleteAllOf(student)
        order.verify(notificationRepository).deleteAllOf(student)
        order.verify(reportRepository).unlinkChatRoomsOf(student)
        order.verify(reportRepository).deleteAllOf(student)
        order.verify(chatMessageRepository).deleteAllInRoomsOf(student)
        order.verify(chatRoomRepository).deleteAllOf(student)
        order.verify(driverScanLogRepository).deleteAllOf(student)
        order.verify(adminInviteCodeUsageRepository).deleteAllOf(student)
        order.verify(adminInviteCodeRepository).deleteAllOf(student)
        order.verify(parcelRepository).deleteAllOf(student)
        order.verify(userRepository).deleteById(1L)
    }

    @Test
    fun `도착했지만 찾아가지 않은 택배가 있으면 탈퇴할 수 없다`() {
        `when`(parcelRepository.existsByOwnerAndStatus(student, ParcelStatus.ARRIVED)).thenReturn(true)

        assertFailsWith<UserException.HasArrivedParcel> { service.withdraw(student) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `다른 관리자가 없으면 마지막 관리자는 탈퇴할 수 없다`() {
        `when`(userRepository.existsByRoleAndIdNot(Role.ADMIN, 10L)).thenReturn(false)

        assertFailsWith<UserException.LastAdmin> { service.withdraw(admin) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `다른 관리자가 있으면 관리자도 탈퇴할 수 있다`() {
        `when`(userRepository.existsByRoleAndIdNot(Role.ADMIN, 10L)).thenReturn(true)

        service.withdraw(admin)

        verify(adminInviteCodeRepository).deleteAllOf(admin)
        verify(userRepository).deleteById(10L)
    }

    @Test
    fun `초대 코드를 발급하는 첫 관리자 계정은 다른 관리자가 있어도 탈퇴할 수 없다`() {
        `when`(userRepository.existsByRoleAndIdNot(Role.ADMIN, 11L)).thenReturn(true)

        assertFailsWith<UserException.InviteCodeIssuer> { service.withdraw(bootstrapAdmin) }

        verifyNoInteractions(*deletingRepositories)
    }
}
