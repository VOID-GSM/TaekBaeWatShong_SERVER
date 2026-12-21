package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.assertEquals

/**
 * 실제 MySQL에서 세션 토큰 해시 조회, 연장 커밋, 같은 키오스크의 이전 세션 정리, 만료 삭제를 확인한다.
 * 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest(properties = ["kiosk.alert.cleanup-cron=-", "kiosk.session.cleanup-cron=-"])
class KioskSessionIntegrationTest @Autowired constructor(
    private val kioskSessionService: KioskSessionService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val driverIds = mutableListOf<Long>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null): User = tx {
        User(
            email = "session-$runId-${userIds.size}@gsm.hs.kr",
            name = "세션-$runId-${userIds.size}",
            provider = AuthProvider.LOCAL,
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun newDriver(): Driver = tx {
        Driver(driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "qr-$runId-${driverIds.size}").also {
            entityManager.persist(it)
            driverIds += it.id
        }
    }

    private fun sessionCountOf(kiosk: User): Long = tx {
        entityManager.createQuery("select count(s) from KioskSession s where s.kiosk.id = :id", java.lang.Long::class.java)
            .setParameter("id", kiosk.id).singleResult.toLong()
    }

    private fun expiresAtOf(sessionId: Long): LocalDateTime = tx { entityManager.find(KioskSession::class.java, sessionId).expiresAt }

    @AfterEach
    fun cleanUp() {
        tx {
            if (userIds.isNotEmpty()) {
                entityManager.createQuery("delete from KioskSession s where s.kiosk.id in :ids or s.claimer.id in :ids")
                    .setParameter("ids", userIds).executeUpdate()
            }
            if (driverIds.isNotEmpty()) {
                entityManager.createQuery("delete from Driver d where d.id in :ids").setParameter("ids", driverIds).executeUpdate()
            }
            if (userIds.isNotEmpty()) {
                entityManager.createQuery("delete from User u where u.id in :ids").setParameter("ids", userIds).executeUpdate()
            }
        }
    }

    @Test
    fun `연 세션은 같은 키오스크에서 확인되고 확인할 때마다 만료 시각이 DB에 연장된다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val issued = kioskSessionService.openForDriver(kiosk, newDriver(), now)

        val resolved = kioskSessionService.resolve(kiosk, issued.token, KioskSessionType.DRIVER, now.plusMinutes(2))

        assertEquals(issued.session.id, resolved.id)
        assertEquals(now.plusMinutes(5), expiresAtOf(issued.session.id))
    }

    @Test
    fun `같은 키오스크에서 새 세션을 열면 이전 세션은 닫히고 다른 키오스크 세션은 남는다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val otherKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val claimer = newUser(Role.STUDENT)
        val first = kioskSessionService.openForDriver(kiosk, newDriver())
        kioskSessionService.openForClaimer(otherKiosk, claimer)

        val second = kioskSessionService.openForClaimer(kiosk, claimer)

        assertThrows<KioskException.InvalidSession> { kioskSessionService.resolve(kiosk, first.token, KioskSessionType.DRIVER) }
        assertEquals(second.session.id, kioskSessionService.resolve(kiosk, second.token, KioskSessionType.CLAIMER).id)
        assertEquals(1L, sessionCountOf(kiosk))
        assertEquals(1L, sessionCountOf(otherKiosk))
    }

    @Test
    fun `다른 키오스크는 남의 세션을 쓰거나 닫을 수 없다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val otherKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val issued = kioskSessionService.openForDriver(kiosk, newDriver())

        assertThrows<KioskException.InvalidSession> { kioskSessionService.resolve(otherKiosk, issued.token, KioskSessionType.DRIVER) }
        kioskSessionService.close(otherKiosk, issued.token)

        assertEquals(1L, sessionCountOf(kiosk))
    }

    @Test
    fun `세션을 닫으면 행이 지워지고 그 토큰은 401이다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val issued = kioskSessionService.openForDriver(kiosk, newDriver())

        kioskSessionService.close(kiosk, issued.token)

        assertEquals(0L, sessionCountOf(kiosk))
        assertThrows<KioskException.InvalidSession> { kioskSessionService.resolve(kiosk, issued.token, KioskSessionType.DRIVER) }
    }

    @Test
    fun `만료 정리는 만료된 세션만 지운다`() {
        val expiredKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val liveKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        kioskSessionService.openForDriver(expiredKiosk, newDriver(), now.minusMinutes(10))
        kioskSessionService.openForDriver(liveKiosk, newDriver(), now)

        kioskSessionService.deleteExpiredSessions(now)

        assertEquals(0L, sessionCountOf(expiredKiosk))
        assertEquals(1L, sessionCountOf(liveKiosk))
    }
}
