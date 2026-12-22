package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.dto.request.KioskClaimRequest
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimableListResponse
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelClaimQr
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelClaimQrRepository
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import com.example.taekbaewatshongserver.global.exception.ParcelException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.time.LocalDateTime
import kotlin.test.assertEquals

class KioskClaimServiceTest {

    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val parcelClaimQrRepository: ParcelClaimQrRepository = mock(ParcelClaimQrRepository::class.java)
    private val kioskSessionService: KioskSessionService = mock(KioskSessionService::class.java)
    private val eventPublisher: ApplicationEventPublisher = mock(ApplicationEventPublisher::class.java)
    private val service = KioskClaimService(parcelRepository, parcelClaimQrRepository, kioskSessionService, eventPublisher)

    private val kiosk = User(id = 1L, email = "kiosk@gsm.hs.kr", name = "키오스크", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.KIOSK)
    private val student = User(id = 2L, email = "s@gsm.hs.kr", name = "학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    // Mockito 매처는 null을 돌려줘 Kotlin non-null 파라미터에 바로 넘기면 NPE가 난다. 매처를 등록한 뒤 실제 값을 넘긴다.
    private fun <T : Any> same(value: T): T {
        ArgumentMatchers.same(value)
        return value
    }

    private fun anyTime(): LocalDateTime {
        ArgumentMatchers.any(LocalDateTime::class.java)
        return LocalDateTime.MIN
    }

    @Test
    fun `운송장은 뒷 4자리만 남기고, 4자리 이하면 모두 가린다`() {
        assertEquals("********9012", KioskClaimableListResponse.ClaimableParcel.mask("123456789012"))
        assertEquals("*2345", KioskClaimableListResponse.ClaimableParcel.mask("12345"))
        assertEquals("****", KioskClaimableListResponse.ClaimableParcel.mask("1234"))
        assertEquals("", KioskClaimableListResponse.ClaimableParcel.mask(""))
    }

    @Test
    fun `만료된 수령 QR이면 폐기하지 않고 400이며 세션을 열지 않는다`() {
        `when`(parcelClaimQrRepository.findByQrToken("qr"))
            .thenReturn(ParcelClaimQr(user = student, qrToken = "qr", expiresAt = LocalDateTime.now().minusSeconds(1)))

        assertThrows<ParcelException.InvalidClaimQr> { service.scanClaimerQr(kiosk, " qr ") }

        verifyNoInteractions(kioskSessionService)
    }

    @Test
    fun `같은 QR이 동시에 쓰여 폐기에 진 쪽은 400이고 세션을 열지 않는다`() {
        `when`(parcelClaimQrRepository.findByQrToken("qr"))
            .thenReturn(ParcelClaimQr(user = student, qrToken = "qr", expiresAt = LocalDateTime.now().plusMinutes(1)))
        `when`(parcelClaimQrRepository.consume("qr")).thenReturn(0)

        assertThrows<ParcelException.InvalidClaimQr> { service.scanClaimerQr(kiosk, "qr") }

        verifyNoInteractions(kioskSessionService)
    }

    @Test
    fun `세션을 연 뒤 탈퇴한 사람의 세션은 401이고 택배를 건드리지 않는다`() {
        student.withdrawnAt = LocalDateTime.now()
        val session = KioskSession(
            tokenHash = "h",
            type = KioskSessionType.CLAIMER,
            kiosk = kiosk,
            claimer = student,
            expiresAt = LocalDateTime.now().plusMinutes(3),
        )
        `when`(kioskSessionService.resolve(same(kiosk), same("token"), same(KioskSessionType.CLAIMER), anyTime())).thenReturn(session)

        assertThrows<KioskException.InvalidSession> { service.getClaimable(kiosk, "token") }
        assertThrows<KioskException.InvalidSession> { service.claim(kiosk, "token", KioskClaimRequest(parcelIds = listOf(10L))) }

        verifyNoInteractions(parcelRepository, eventPublisher)
    }

    @Test
    fun `택배 ID 목록에 null이 있으면 세션을 보기 전에 400이고 택배를 건드리지 않는다`() {
        assertThrows<KioskException.InvalidParcelIds> { service.claim(kiosk, "token", KioskClaimRequest(parcelIds = listOf(10L, null))) }

        verifyNoInteractions(kioskSessionService, parcelRepository, eventPublisher)
    }
}
