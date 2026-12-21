package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.transaction.support.TransactionTemplate
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 실제 서블릿 컨테이너와 MySQL(CI의 mysql:8.0 서비스)로 키오스크 사람 세션(QR 확인 → 세션 헤더 → 종료)의 권한과 저장 결과를 확인한다.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["kiosk.alert.cleanup-cron=-", "kiosk.session.cleanup-cron=-"],
)
class KioskSessionHttpIntegrationTest @Autowired constructor(
    private val jwtTokenProvider: JwtTokenProvider,
    private val objectMapper: ObjectMapper,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    @LocalServerPort private val port: Int,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val driverIds = mutableListOf<Long>()
    private val http = HttpClient.newHttpClient()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null): User = tx {
        User(
            email = "kiosk-session-$runId-${userIds.size}@gsm.hs.kr",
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
        Driver(driverName = "김택배", deliveryCompany = "CJ대한통운", qrToken = "driver-$runId-${driverIds.size}").also {
            entityManager.persist(it)
            driverIds += it.id
        }
    }

    private fun call(user: User, method: String, path: String, body: String = "{}", session: String? = null): Pair<Int, JsonNode> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}")
            .apply { session?.let { header(KioskSessionService.HEADER, it) } }
            .method(method, HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.statusCode() to objectMapper.readTree(response.body().ifBlank { "{}" })
    }

    private fun scanDriver(kiosk: User, qrToken: String) = call(kiosk, "POST", "/parcel/kiosk/driver/scan", """{"qrToken":"$qrToken"}""")

    private fun count(jpql: String, id: Long): Long = tx {
        entityManager.createQuery(jpql, java.lang.Long::class.java).setParameter("id", id).singleResult.toLong()
    }

    private fun scanLogCountBy(user: User) = count("select count(l) from DriverScanLog l where l.scannedBy.id = :id", requireNotNull(user.id))

    private fun sessionCountOf(kiosk: User) = count("select count(s) from KioskSession s where s.kiosk.id = :id", requireNotNull(kiosk.id))

    @AfterEach
    fun cleanUp() {
        tx {
            if (userIds.isNotEmpty()) {
                listOf(
                    "delete from KioskSession s where s.kiosk.id in :ids or s.claimer.id in :ids",
                    "delete from DriverScanLog l where l.scannedBy.id in :ids",
                ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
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
    fun `키오스크가 기사 QR을 확인하면 키오스크 이름으로 스캔 기록을 남기고 기사 세션을 준다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val driver = newDriver()

        val (status, body) = scanDriver(kiosk, driver.qrToken)

        assertEquals(200, status, body.toString())
        assertEquals(driver.id, body["driver"]["driverId"].asLong())
        assertEquals("김택배", body["driver"]["driverName"].textValue())
        assertEquals("CJ대한통운", body["driver"]["deliveryCompany"].textValue())
        assertTrue(body["sessionToken"].textValue().length == 43, body.toString())
        assertTrue(body.has("expiresAt") && body.has("scannedAt"), body.toString())
        assertEquals(1L, scanLogCountBy(kiosk))
        assertEquals(1L, sessionCountOf(kiosk))
    }

    @Test
    fun `발급된 적 없는 기사 QR이면 404이고 스캔 기록과 세션을 남기지 않는다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)

        val (status, body) = scanDriver(kiosk, "unknown-$runId")

        assertEquals(404, status)
        assertEquals("유효하지 않은 QR 토큰입니다.", body["message"].textValue())
        assertEquals(0L, scanLogCountBy(kiosk))
        assertEquals(0L, sessionCountOf(kiosk))
    }

    @Test
    fun `기사 QR이 비어 있으면 400이다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)

        assertEquals(400, scanDriver(kiosk, " ").first)
    }

    @Test
    fun `키오스크 기사 QR 확인은 키오스크 계정만 쓸 수 있다`() {
        val driver = newDriver()

        listOf(newUser(Role.ADMIN, AdminType.STAFF), newUser(Role.ADMIN, AdminType.DRIVER), newUser(Role.STUDENT)).forEach {
            assertEquals(403, scanDriver(it, driver.qrToken).first, "${it.role} ${it.adminType}")
        }
    }

    @Test
    fun `세션을 종료하면 204이고, 같은 키오스크의 세션 행이 지워진다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val token = scanDriver(kiosk, newDriver().qrToken).second["sessionToken"].textValue()

        val (status) = call(kiosk, "DELETE", "/parcel/kiosk/session", session = token)

        assertEquals(204, status)
        assertEquals(0L, sessionCountOf(kiosk))
        assertEquals(204, call(kiosk, "DELETE", "/parcel/kiosk/session", session = token).first)
    }
}
