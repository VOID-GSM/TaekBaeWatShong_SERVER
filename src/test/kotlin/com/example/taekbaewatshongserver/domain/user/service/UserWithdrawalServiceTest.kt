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
import org.junit.jupiter.api.Test
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UserWithdrawalServiceTest {

    private val student = user(1L, "student@gsm.hs.kr", AuthProvider.DATAGSM, Role.STUDENT)
    private val admin = user(10L, "admin@gsm.hs.kr", AuthProvider.GOOGLE, Role.ADMIN)
    private val bootstrapAdmin = user(11L, "teamvoid0107@gmail.com", AuthProvider.GOOGLE, Role.ADMIN)

    private val userRepository = mock(UserRepository::class.java)
    private val parcelRepository = mock(ParcelRepository::class.java)
    private val notificationRepository = mock(NotificationRepository::class.java)
    private val notificationSettingRepository = mock(NotificationSettingRepository::class.java)
    private val deviceTokenRepository = mock(DeviceTokenRepository::class.java)
    private val refreshTokenRepository = mock(RefreshTokenRepository::class.java)
    private val reportRepository = mock(ReportRepository::class.java)

    private val service = UserWithdrawalService(
        userRepository = userRepository,
        parcelRepository = parcelRepository,
        notificationRepository = notificationRepository,
        notificationSettingRepository = notificationSettingRepository,
        deviceTokenRepository = deviceTokenRepository,
        refreshTokenRepository = refreshTokenRepository,
        reportRepository = reportRepository,
        adminBootstrap = AdminBootstrap("teamvoid0107@gmail.com"),
    )

    private val deletingRepositories = arrayOf(
        notificationRepository,
        notificationSettingRepository,
        deviceTokenRepository,
        refreshTokenRepository,
        reportRepository,
    )

    private fun user(id: Long, email: String, provider: AuthProvider, role: Role) = User(
        id = id,
        email = email,
        name = "사용자$id",
        provider = provider,
        providerId = "p-$id",
        role = role,
    )

    // 필터가 넘긴 객체와 트랜잭션 안에서 다시 읽은 객체는 서로 다르다.
    private fun managedCopyOf(user: User): User = user(requireNotNull(user.id), user.email, user.provider, user.role)
        .also { `when`(userRepository.findById(requireNotNull(user.id))).thenReturn(Optional.of(it)) }

    @Test
    fun `탈퇴하면 본인 기록을 지우고 다시 읽은 계정을 익명화한다`() {
        val managed = managedCopyOf(student)

        service.withdraw(student)

        val order = inOrder(*deletingRepositories, parcelRepository, userRepository)
        order.verify(refreshTokenRepository).deleteAllOf(student)
        order.verify(deviceTokenRepository).deleteAllOf(student)
        order.verify(notificationSettingRepository).deleteAllOf(student)
        order.verify(notificationRepository).deleteAllOf(student)
        order.verify(reportRepository).deleteAllOf(student)
        order.verify(parcelRepository).deleteAllOf(student)
        order.verify(userRepository).findById(1L)
        assertTrue(managed.isWithdrawn)
        assertEquals("탈퇴한 사용자", managed.name)
        verify(userRepository, never()).deleteById(1L)
    }

    @Test
    fun `도착했지만 찾아가지 않은 택배가 있으면 탈퇴할 수 없다`() {
        `when`(parcelRepository.existsByOwnerAndStatus(student, ParcelStatus.ARRIVED)).thenReturn(true)

        assertFailsWith<UserException.HasArrivedParcel> { service.withdraw(student) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `탈퇴하지 않은 다른 관리자가 없으면 마지막 관리자는 탈퇴할 수 없다`() {
        `when`(userRepository.existsByRoleAndIdNotAndWithdrawnAtIsNull(Role.ADMIN, 10L)).thenReturn(false)

        assertFailsWith<UserException.LastAdmin> { service.withdraw(admin) }

        verifyNoInteractions(*deletingRepositories)
    }

    @Test
    fun `다른 관리자가 있으면 관리자도 탈퇴할 수 있다`() {
        `when`(userRepository.existsByRoleAndIdNotAndWithdrawnAtIsNull(Role.ADMIN, 10L)).thenReturn(true)
        val managed = managedCopyOf(admin)

        service.withdraw(admin)

        assertTrue(managed.isWithdrawn)
    }

    @Test
    fun `초대 코드를 발급하는 첫 관리자 계정은 다른 관리자가 있어도 탈퇴할 수 없다`() {
        `when`(userRepository.existsByRoleAndIdNotAndWithdrawnAtIsNull(Role.ADMIN, 11L)).thenReturn(true)

        assertFailsWith<UserException.InviteCodeIssuer> { service.withdraw(bootstrapAdmin) }

        verifyNoInteractions(*deletingRepositories)
    }
}
