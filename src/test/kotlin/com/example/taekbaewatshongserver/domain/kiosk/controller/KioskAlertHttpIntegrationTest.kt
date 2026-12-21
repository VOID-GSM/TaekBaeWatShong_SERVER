package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.jwt.JwtTokenProvider
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.transaction.support.TransactionTemplate
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 실제 Tomcat과 MySQL(CI의 mysql:8.0 서비스)로 multipart 크기 상한이 application.yml → Tomcat → GlobalExceptionHandler까지
 * 이어지는지 확인한다. standalone MockMvc는 multipart 상한을 적용하지 않으므로 여기서만 드러난다.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["kiosk.alert.cleanup-cron=-"],
)
class KioskAlertHttpIntegrationTest @Autowired constructor(
    private val jwtTokenProvider: JwtTokenProvider,
    private val objectMapper: ObjectMapper,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    @LocalServerPort private val port: Int,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val alertIds = mutableListOf<Long>()
    private val http = HttpClient.newHttpClient()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newStaff(): User = tx {
        User(
            email = "kiosk-$runId-${userIds.size}@gsm.hs.kr",
            name = "키오스크-$runId-${userIds.size}",
            provider = AuthProvider.LOCAL,
            role = Role.ADMIN,
            adminType = AdminType.STAFF,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun token(user: User) = "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}"

    private fun jpeg(size: Int): ByteArray = ByteArray(size).also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
        it[2] = 0xFF.toByte()
        it[3] = 0xE0.toByte()
    }

    private fun upload(user: User, image: ByteArray, occurredAt: LocalDateTime, eventId: String? = null): HttpResponse<String> {
        val boundary = "kiosk-$runId"
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Disposition: form-data; name=\"occurredAt\"\r\n\r\n$occurredAt\r\n".toByteArray())
            eventId?.let { write("--$boundary\r\nContent-Disposition: form-data; name=\"eventId\"\r\n\r\n$it\r\n".toByteArray()) }
            write(
                "--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"alert.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
                    .toByteArray(),
            )
            write(image)
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/parcel/kiosk/alerts"))
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .header("Authorization", token(user))
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun getImage(user: User, alertId: Long): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/parcel/kiosk/alerts/$alertId/image"))
            .header("Authorization", token(user))
            .GET()
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray())
    }

    @AfterEach
    fun cleanUp() {
        tx {
            if (alertIds.isNotEmpty()) {
                entityManager.createQuery("delete from KioskAlertImage i where i.alert.id in :ids").setParameter("ids", alertIds).executeUpdate()
                entityManager.createQuery("delete from KioskAlert a where a.id in :ids").setParameter("ids", alertIds).executeUpdate()
            }
            if (userIds.isNotEmpty()) {
                entityManager.createQuery("delete from User u where u.id in :ids").setParameter("ids", userIds).executeUpdate()
            }
        }
    }

    @Test
    fun `Spring 기본 상한 1MB보다 큰 사진도 2MB 이하면 저장되고 같은 바이트로 내려준다`() {
        val staff = newStaff()
        val image = jpeg(1_500_000)

        val created = upload(staff, image, LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS))

        assertEquals(201, created.statusCode(), created.body())
        val alertId = objectMapper.readTree(created.body())["id"].asLong().also { alertIds += it }

        val fetched = getImage(staff, alertId)
        assertEquals(200, fetched.statusCode())
        assertEquals("image/jpeg", fetched.headers().firstValue("Content-Type").orElse(""))
        val cacheControl = fetched.headers().firstValue("Cache-Control").orElse("")
        assertTrue("no-store" in cacheControl && "private" in cacheControl, cacheControl)
        assertContentEquals(image, fetched.body())
    }

    @Test
    fun `정확히 2MB인 사진은 저장된다`() {
        val staff = newStaff()

        val created = upload(staff, jpeg(2_097_152), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS))

        assertEquals(201, created.statusCode(), created.body())
        alertIds += objectMapper.readTree(created.body())["id"].asLong()
    }

    @Test
    fun `2MB를 넘는 사진은 컨테이너가 거부하고 JSON message로 413을 준다`() {
        val staff = newStaff()

        val response = upload(staff, jpeg(2_097_153), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS))

        assertEquals(413, response.statusCode(), response.body())
        assertEquals("파일 크기는 2MB 이하여야 합니다.", objectMapper.readTree(response.body())["message"].asText())
    }

    // 요청 상한(3MB)을 크게 넘어도 Tomcat이 남은 본문을 읽어 버리고(max-swallow-size) 413 JSON을 끝까지 보내야 한다.
    @Test
    fun `요청 상한을 크게 넘는 4MB 사진도 연결이 끊기지 않고 JSON message로 413을 준다`() {
        val staff = newStaff()

        val response = upload(staff, jpeg(4 * 1024 * 1024), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS))

        assertEquals(413, response.statusCode(), response.body())
        assertEquals("파일 크기는 2MB 이하여야 합니다.", objectMapper.readTree(response.body())["message"].asText())
    }

    private fun alertCountOf(eventId: String): Long = tx {
        entityManager.createQuery("select count(a) from KioskAlert a where a.eventId = :eventId", java.lang.Long::class.java)
            .setParameter("eventId", eventId).singleResult.toLong()
    }

    @Test
    fun `같은 사건 ID로 다시 올리면 새로 저장하지 않고 200으로 처음 기록 ID를 준다`() {
        val staff = newStaff()
        val eventId = "event-$runId"
        val occurredAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)

        val first = upload(staff, jpeg(1024), occurredAt, eventId)
        val retried = upload(staff, jpeg(1024), occurredAt, eventId)

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(200, retried.statusCode(), retried.body())
        val firstId = objectMapper.readTree(first.body())["id"].asLong().also { alertIds += it }
        assertEquals(firstId, objectMapper.readTree(retried.body())["id"].asLong())
        assertEquals(1L, alertCountOf(eventId))
    }

    @Test
    fun `같은 사건 ID가 동시에 여러 번 와도 기록은 하나만 남고 모두 같은 ID를 받는다`() {
        val staff = newStaff()
        val eventId = "race-$runId"
        val occurredAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val executor = Executors.newFixedThreadPool(5)
        val start = CountDownLatch(1)

        val responses = try {
            (1..5).map {
                executor.submit(
                    Callable {
                        start.await()
                        upload(staff, jpeg(1024), occurredAt, eventId)
                    },
                )
            }.also { start.countDown() }.map { it.get(20, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }

        val summary = responses.joinToString { "${it.statusCode()} ${it.body()}" }
        assertTrue(responses.all { it.statusCode() == 201 || it.statusCode() == 200 }, summary)
        val ids = responses.map { objectMapper.readTree(it.body())["id"].asLong() }.toSet()
        alertIds += ids
        assertEquals(1, ids.size, summary)
        assertEquals(1, responses.count { it.statusCode() == 201 }, summary)
        assertEquals(1L, alertCountOf(eventId))
    }

    @Test
    fun `닫는 경계 문자열이 없는 깨진 multipart 본문은 500이 아니라 JSON message로 400을 준다`() {
        val staff = newStaff()
        val boundary = "kiosk-$runId"
        val truncated = "--$boundary\r\nContent-Disposition: form-data; name=\"occurredAt\"\r\n\r\n${LocalDateTime.now()}"
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/parcel/kiosk/alerts"))
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .header("Authorization", token(staff))
            .POST(HttpRequest.BodyPublishers.ofString(truncated))
            .build()

        val response = http.send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(400, response.statusCode(), response.body())
        assertEquals("multipart 요청 형식이 올바르지 않습니다.", objectMapper.readTree(response.body())["message"].asText())
    }

    @Test
    fun `없는 기록의 사진은 JSON message로 404를 준다`() {
        val staff = newStaff()

        val response = getImage(staff, Long.MAX_VALUE)

        assertEquals(404, response.statusCode())
        assertEquals(
            "존재하지 않거나 보관 기간이 지난 기록입니다.",
            objectMapper.readTree(response.body())["message"].asText(),
        )
    }
}
