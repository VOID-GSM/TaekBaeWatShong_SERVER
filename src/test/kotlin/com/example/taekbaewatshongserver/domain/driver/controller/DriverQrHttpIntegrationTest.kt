package com.example.taekbaewatshongserver.domain.driver.controller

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
 * 실제 서블릿 컨테이너와 MySQL(CI의 mysql:8.0 서비스)로 택배기사 QR 발급·스캔 권한을 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DriverQrHttpIntegrationTest @Autowired constructor(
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
            email = "driver-qr-$runId-${userIds.size}@gsm.hs.kr",
            name = "기사QR-$runId-${userIds.size}",
            provider = AuthProvider.DATAGSM,
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun call(user: User, path: String, body: String): Pair<Int, JsonNode> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.statusCode() to objectMapper.readTree(response.body().ifBlank { "{}" })
    }

    private fun createQr(user: User) = call(user, "/qr", """{"driverName":"김택배-$runId","deliveryCompany":"CJ대한통운"}""")

    @AfterEach
    fun cleanUp() {
        tx {
            if (driverIds.isNotEmpty()) {
                entityManager.createQuery("delete from DriverScanLog l where l.driver.id in :ids").setParameter("ids", driverIds).executeUpdate()
                entityManager.createQuery("delete from Driver d where d.id in :ids").setParameter("ids", driverIds).executeUpdate()
            }
            if (userIds.isNotEmpty()) {
                entityManager.createQuery("delete from User u where u.id in :ids").setParameter("ids", userIds).executeUpdate()
            }
        }
    }

    @Test
    fun `학생과 관리자는 택배기사 QR을 발급할 수 있다`() {
        listOf(newUser(Role.STUDENT), newUser(Role.ADMIN, AdminType.STAFF), newUser(Role.ADMIN, AdminType.DRIVER)).forEach { user ->
            val (status, body) = createQr(user)

            assertEquals(201, status, "${user.role} ${user.adminType} $body")
            driverIds += body["id"].asLong()
            assertTrue(body["qrImageUrl"].textValue().startsWith("data:image/png;base64,"))
        }
    }

    @Test
    fun `학생회 학생이 아니어도 학생이면 발급할 수 있다`() {
        val student = newUser(Role.STUDENT).also { tx { entityManager.find(User::class.java, it.id).studentCouncil = false } }

        val (status, body) = createQr(student)

        assertEquals(201, status, body.toString())
        driverIds += body["id"].asLong()
    }

    @Test
    fun `선생님과 키오스크 계정은 택배기사 QR을 발급할 수 없다`() {
        listOf(newUser(Role.TEACHER), newUser(Role.ADMIN, AdminType.KIOSK)).forEach { user ->
            assertEquals(403, createQr(user).first, "${user.role} ${user.adminType}")
        }
    }

    @Test
    fun `학생은 발급만 할 수 있고 기사 QR 스캔은 지금처럼 관리자만 할 수 있다`() {
        val student = newUser(Role.STUDENT)
        val (_, created) = createQr(student)
        driverIds += created["id"].asLong()
        val qrToken = created["qrToken"].textValue()

        assertEquals(403, call(student, "/qr/scan", """{"qrToken":"$qrToken"}""").first)
        assertEquals(200, call(newUser(Role.ADMIN, AdminType.STAFF), "/qr/scan", """{"qrToken":"$qrToken"}""").first)
    }
}
