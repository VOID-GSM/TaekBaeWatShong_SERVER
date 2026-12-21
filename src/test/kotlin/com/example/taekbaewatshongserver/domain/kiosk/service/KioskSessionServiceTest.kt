package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KioskSessionServiceTest {

    private val kioskSessionRepository: KioskSessionRepository = mock(KioskSessionRepository::class.java)
    private val service = KioskSessionService(kioskSessionRepository)

    private val now = LocalDateTime.of(2026, 12, 21, 10, 0, 0)
    private val kiosk = user(1L, Role.ADMIN, AdminType.KIOSK)
    private val otherKiosk = user(2L, Role.ADMIN, AdminType.KIOSK)
    private val student = user(3L, Role.STUDENT)
    private val driver = Driver(id = 9L, driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "qr")

    private fun user(id: Long, role: Role, adminType: AdminType? = null) = User(
        id = id,
        email = "u$id@gsm.hs.kr",
        name = "사용자$id",
        provider = AuthProvider.LOCAL,
        role = role,
        adminType = adminType,
    )

    private fun stubSave() {
        `when`(kioskSessionRepository.save(ArgumentMatchers.any(KioskSession::class.java))).thenAnswer { it.getArgument<KioskSession>(0) }
    }

    private fun savedSession(): KioskSession {
        val captor = ArgumentCaptor.forClass(KioskSession::class.java)
        verify(kioskSessionRepository).save(captor.capture())
        return captor.value
    }

    // 실제 토큰으로 저장된 해시를 얻기 위해 세션을 한 번 열고, 그 행을 조회 결과로 돌려준다.
    private fun openedSession(type: KioskSessionType = KioskSessionType.DRIVER, owner: User = kiosk, expiresAt: LocalDateTime? = null): Pair<String, KioskSession> {
        stubSave()
        val issued = if (type == KioskSessionType.DRIVER) service.openForDriver(owner, driver, now) else service.openForClaimer(owner, student, now)
        expiresAt?.let { issued.session.expiresAt = it }
        `when`(kioskSessionRepository.findByTokenHash(issued.session.tokenHash)).thenReturn(issued.session)
        return issued.token to issued.session
    }

    @Test
    fun `세션을 열면 그 키오스크의 이전 세션을 먼저 닫고 토큰 원문이 아닌 해시를 3분 유효로 저장한다`() {
        stubSave()

        val issued = service.openForDriver(kiosk, driver, now)

        val order = inOrder(kioskSessionRepository)
        order.verify(kioskSessionRepository).deleteAllOfKiosk(kiosk)
        order.verify(kioskSessionRepository).save(ArgumentMatchers.any(KioskSession::class.java))
        val saved = savedSession()
        assertEquals(KioskSessionType.DRIVER, saved.type)
        assertSame(kiosk, saved.kiosk)
        assertSame(driver, saved.driver)
        assertEquals(now.plusMinutes(3), saved.expiresAt)
        assertNotEquals(issued.token, saved.tokenHash)
        assertEquals(64, saved.tokenHash.length)
        assertTrue(issued.token.matches(Regex("^[A-Za-z0-9_-]{43}$")), issued.token)
    }

    @Test
    fun `수령자 세션은 수령자를 담고 기사는 비운다`() {
        stubSave()

        service.openForClaimer(kiosk, student, now)

        val saved = savedSession()
        assertEquals(KioskSessionType.CLAIMER, saved.type)
        assertSame(student, saved.claimer)
        assertEquals(null, saved.driver)
    }

    @Test
    fun `세션 토큰을 확인하면 그 시각부터 3분으로 연장한다`() {
        val (token, session) = openedSession()

        val resolved = service.resolve(kiosk, "  $token  ", KioskSessionType.DRIVER, now.plusMinutes(2))

        assertSame(session, resolved)
        assertEquals(now.plusMinutes(5), session.expiresAt)
    }

    @Test
    fun `다른 키오스크가 연 세션은 401이다`() {
        val (token) = openedSession(owner = otherKiosk)

        val e = assertThrows<KioskException.InvalidSession> { service.resolve(kiosk, token, KioskSessionType.DRIVER, now) }

        assertEquals(HttpStatus.UNAUTHORIZED, e.status)
        assertEquals("키오스크 세션이 없거나 만료되었습니다. QR을 다시 스캔해 주세요.", e.message)
    }

    @Test
    fun `종류가 다른 세션은 401이다`() {
        val (token) = openedSession(type = KioskSessionType.CLAIMER)

        assertThrows<KioskException.InvalidSession> { service.resolve(kiosk, token, KioskSessionType.DRIVER, now) }
    }

    @Test
    fun `만료 시각과 같거나 지났으면 401이고 연장하지 않는다`() {
        val (token, session) = openedSession(expiresAt = now)

        assertThrows<KioskException.InvalidSession> { service.resolve(kiosk, token, KioskSessionType.DRIVER, now) }

        assertEquals(now, session.expiresAt)
    }

    @Test
    fun `헤더가 없거나 공백이거나 모르는 토큰이면 401이다`() {
        listOf(null, "", "   ", "unknown-token").forEach {
            assertThrows<KioskException.InvalidSession>(it.toString()) { service.resolve(kiosk, it, KioskSessionType.DRIVER, now) }
        }
    }

    @Test
    fun `세션 종료는 이 키오스크의 그 토큰 해시만 지우고, 헤더가 없으면 아무것도 하지 않는다`() {
        val (token, session) = openedSession()

        service.close(kiosk, token)

        verify(kioskSessionRepository).deleteByKioskAndTokenHash(kiosk, session.tokenHash)

        val untouched = mock(KioskSessionRepository::class.java)
        KioskSessionService(untouched).apply {
            close(kiosk, null)
            close(kiosk, "  ")
        }
        verifyNoInteractions(untouched)
    }

    @Test
    fun `만료 정리는 주어진 시각 기준으로 지운 행 수를 돌려준다`() {
        `when`(kioskSessionRepository.deleteAllExpired(now)).thenReturn(4)

        assertEquals(4, service.deleteExpiredSessions(now))
    }
}
