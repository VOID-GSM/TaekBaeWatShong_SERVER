package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.parcel.entity.ArrivalSource
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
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
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/**
 * 실제 서블릿 컨테이너와 MySQL(CI의 mysql:8.0 서비스)로 택배기사 택배 목록 조회와 일괄 도착 처리의 권한·부분 실패·알림을 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ParcelBulkArrivalHttpIntegrationTest @Autowired constructor(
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
            email = "bulk-$runId-${userIds.size}@gsm.hs.kr",
            name = "일괄-$runId-${userIds.size}",
            provider = AuthProvider.DATAGSM,
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun newDriver(deliveryCompany: String = "CJ대한통운"): Driver = tx {
        Driver(driverName = "김택배", deliveryCompany = deliveryCompany, qrToken = "bulk-$runId-${driverIds.size}")
            .also {
                entityManager.persist(it)
                driverIds += it.id
            }
    }

    private fun newParcel(
        owner: User,
        suffix: String,
        deliveryCompany: String = "CJ",
        status: ParcelStatus = ParcelStatus.PENDING,
        arrivalSource: ArrivalSource? = null,
    ): Parcel = tx {
        Parcel(
            deliveryCompany = deliveryCompany,
            invoiceNumber = InvoiceNumber.from("B$runId$suffix"),
            alias = "운동화",
            owner = entityManager.getReference(User::class.java, owner.id),
            status = status,
            arrivedAt = if (status == ParcelStatus.PENDING) null else LocalDateTime.now().minusHours(2).truncatedTo(ChronoUnit.SECONDS),
            claimedAt = if (status == ParcelStatus.CLAIMED) LocalDateTime.now() else null,
            arrivalSource = arrivalSource,
        ).also { entityManager.persist(it) }
    }

    private fun call(user: User, method: String, path: String, body: String = "{}"): Pair<Int, JsonNode> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}")
            .method(method, HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return response.statusCode() to objectMapper.readTree(response.body().ifBlank { "{}" })
    }

    private fun bulk(user: User, invoiceNumbers: List<String>, zone: String? = null) = call(
        user,
        "PATCH",
        "/parcel/complete/bulk",
        objectMapper.writeValueAsString(mapOf("invoiceNumbers" to invoiceNumbers, "zone" to zone)),
    )

    private fun notificationTypes(parcel: Parcel): List<NotificationType> = tx {
        entityManager.createQuery("select n.type from Notification n where n.parcel.id = :id order by n.id", NotificationType::class.java)
            .setParameter("id", parcel.id).resultList
    }

    // 알림은 커밋 뒤 비동기로 저장된다.
    private fun awaitNotifications(parcel: Parcel, count: Int): List<NotificationType> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (notificationTypes(parcel).size < count && System.nanoTime() < deadline) Thread.sleep(50)
        return notificationTypes(parcel)
    }

    private fun reload(parcel: Parcel): Parcel = tx { entityManager.find(Parcel::class.java, parcel.id) }

    @AfterEach
    fun cleanUp() {
        tx {
            if (userIds.isNotEmpty()) {
                listOf(
                    "delete from Notification n where n.recipient.id in :ids",
                    "delete from Parcel p where p.owner.id in :ids",
                    "delete from User u where u.id in :ids",
                ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
            }
            if (driverIds.isNotEmpty()) {
                entityManager.createQuery("delete from Driver d where d.id in :ids").setParameter("ids", driverIds).executeUpdate()
            }
        }
    }

    @Test
    fun `기사의 택배 목록은 택배사 표기가 달라도 같은 택배사의 도착 스캔이 필요한 택배만 보여 준다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val owner = newUser(Role.STUDENT)
        val driver = newDriver("CJ대한통운")
        val short = newParcel(owner, "1", "CJ")
        val spaced = newParcel(owner, "2", "CJ 대한통운")
        val carrierArrived = newParcel(owner, "3", "CJ대한통운", ParcelStatus.ARRIVED, ArrivalSource.CARRIER)
        newParcel(owner, "4", "한진")
        newParcel(owner, "5", "CJ", ParcelStatus.ARRIVED, ArrivalSource.SCAN)
        newParcel(owner, "6", "CJ", ParcelStatus.CLAIMED, ArrivalSource.SCAN)

        val (status, body) = call(staff, "GET", "/qr/${driver.id}/parcels")

        assertEquals(200, status)
        assertEquals("CJ대한통운", body["deliveryCompany"].textValue())
        val mine = body["parcels"].filter { it["invoiceNumber"].textValue().startsWith("B$runId") }
        assertEquals(listOf(short.id, spaced.id, carrierArrived.id), mine.map { it["id"].longValue() })
        assertEquals(listOf(false, false, true), mine.map { it["isAwaitingScan"].booleanValue() })
        assertEquals(owner.name, mine.first()["ownerName"].textValue())
        assertEquals(404, call(staff, "GET", "/qr/0/parcels").first)
    }

    @Test
    fun `일괄 도착 처리는 일부가 실패해도 나머지를 처리하고 택배마다 알림을 보낸다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val owner = newUser(Role.STUDENT)
        val first = newParcel(owner, "1")
        val second = newParcel(owner, "2")
        val carrierArrived = newParcel(owner, "3", status = ParcelStatus.ARRIVED, arrivalSource = ArrivalSource.CARRIER)
        val carrierArrivedAt = reload(carrierArrived).arrivedAt
        val claimed = newParcel(owner, "4", status = ParcelStatus.CLAIMED, arrivalSource = ArrivalSource.SCAN)

        val (status, body) = bulk(
            staff,
            listOf(first.invoiceNumber, second.invoiceNumber, carrierArrived.invoiceNumber, claimed.invoiceNumber, "B${runId}9", "-"),
            zone = "B",
        )

        assertEquals(200, status)
        assertEquals(setOf(first.id, second.id, carrierArrived.id), body["arrived"].map { it["id"].longValue() }.toSet())
        assertEquals(
            mapOf(claimed.invoiceNumber to "INVALID_STATUS", "B${runId}9" to "NOT_FOUND", "-" to "INVALID_INVOICE"),
            body["failed"].associate { it["invoiceNumber"].textValue() to it["reason"].textValue() },
        )
        listOf(first, second).forEach {
            assertEquals(ParcelStatus.ARRIVED, reload(it).status)
            assertEquals(listOf(NotificationType.ARRIVED), awaitNotifications(it, 1))
        }
        assertEquals(ArrivalSource.SCAN, reload(carrierArrived).arrivalSource)
        assertEquals(carrierArrivedAt, reload(carrierArrived).arrivedAt)
        assertEquals(listOf(NotificationType.ZONE_ASSIGNED), awaitNotifications(carrierArrived, 1))
        assertEquals(ParcelStatus.CLAIMED, reload(claimed).status)
    }

    @Test
    fun `기사 택배 목록과 일괄 도착 처리는 학생생활안전부 관리자만 쓸 수 있다`() {
        val driver = newDriver()
        val owner = newUser(Role.STUDENT)
        val parcel = newParcel(owner, "1")

        listOf(owner, newUser(Role.TEACHER), newUser(Role.ADMIN, AdminType.DRIVER), newUser(Role.ADMIN, AdminType.KIOSK)).forEach {
            assertEquals(403, call(it, "GET", "/qr/${driver.id}/parcels").first, "${it.role}/${it.adminType}")
            assertEquals(403, bulk(it, listOf(parcel.invoiceNumber)).first, "${it.role}/${it.adminType}")
        }
        assertEquals(ParcelStatus.PENDING, reload(parcel).status)
    }

    @Test
    fun `일괄 도착 처리는 운송장을 1개 이상 50개 이하로 보내야 한다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)

        assertEquals(400, bulk(staff, emptyList()).first)
        assertEquals(400, bulk(staff, (1..51).map { "B$runId$it" }).first)
    }
}
