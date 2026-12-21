package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    private fun newParcel(owner: User, suffix: String, status: ParcelStatus = ParcelStatus.ARRIVED, delegate: User? = null): Parcel = tx {
        Parcel(
            deliveryCompany = "CJ대한통운",
            invoiceNumber = InvoiceNumber.from("12345678$suffix$runId"),
            alias = "상품$suffix",
            owner = entityManager.getReference(User::class.java, owner.id),
            zone = Zone.B,
            status = status,
            arrivedAt = if (status == ParcelStatus.PENDING) null else LocalDateTime.now().minusHours(1),
            delegate = delegate?.let { entityManager.getReference(User::class.java, it.id) },
        ).also { entityManager.persist(it) }
    }

    private fun issueQr(user: User): String {
        val (status, body) = call(user, "POST", "/parcel/claim-qr")
        assertEquals(201, status, body.toString())
        return body["qrToken"].textValue()
    }

    private fun scanClaimer(kiosk: User, qrToken: String) = call(kiosk, "POST", "/parcel/kiosk/claimer/scan", """{"qrToken":"$qrToken"}""")

    private fun claim(kiosk: User, session: String?, vararg parcelIds: Long) = call(kiosk, "PATCH", "/parcel/kiosk/claim", """{"parcelIds":[${parcelIds.joinToString(",")}]}""", session)

    private fun parcelOf(id: Long): Parcel = tx {
        entityManager.createQuery("select p from Parcel p left join fetch p.claimedBy where p.id = :id", Parcel::class.java)
            .setParameter("id", id).singleResult
    }

    private fun awaitNotifications(user: User, count: Int): List<NotificationType> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (notificationTypesOf(user).size < count && System.nanoTime() < deadline) Thread.sleep(50)
        return notificationTypesOf(user)
    }

    private fun notificationTypesOf(user: User): List<NotificationType> = tx {
        entityManager.createQuery("select n.type from Notification n where n.recipient.id = :id order by n.id", NotificationType::class.java)
            .setParameter("id", user.id).resultList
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
                    "delete from Notification n where n.recipient.id in :ids",
                    "delete from Parcel p where p.owner.id in :ids",
                    "delete from ParcelClaimQr q where q.user.id in :ids",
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

    @Test
    fun `수령 QR로 세션을 열면 본인·대리 수령 택배 중 도착한 것만 가려진 운송장으로 보여 주고 여러 개를 한 번에 회수한다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val stranger = newUser(Role.TEACHER)
        val own = newParcel(student, "01")
        val delegated = newParcel(friend, "02", delegate = student)
        val pending = newParcel(student, "03", status = ParcelStatus.PENDING)
        val others = newParcel(stranger, "04")

        val (scanStatus, scanned) = scanClaimer(kiosk, issueQr(student))
        assertEquals(200, scanStatus, scanned.toString())
        assertEquals(student.id, scanned["claimer"]["userId"].asLong())
        assertEquals(student.name, scanned["claimer"]["name"].textValue())
        assertEquals(2L, scanned["claimableCount"].asLong())
        val session = scanned["sessionToken"].textValue()

        val (listStatus, listed) = call(kiosk, "GET", "/parcel/kiosk/claimable", session = session)
        assertEquals(200, listStatus, listed.toString())
        val parcels = listed["parcels"].associateBy { it["parcelId"].asLong() }
        assertEquals(setOf(own.id, delegated.id), parcels.keys)
        val ownRow = parcels.getValue(own.id)
        assertEquals("*".repeat(own.invoiceNumber.length - 4) + own.invoiceNumber.takeLast(4), ownRow["maskedInvoiceNumber"].textValue())
        assertEquals(false, ownRow["delegated"].booleanValue())
        assertEquals("B", ownRow["zone"].textValue())
        assertEquals(friend.name, parcels.getValue(delegated.id)["ownerName"].textValue())
        assertEquals(true, parcels.getValue(delegated.id)["delegated"].booleanValue())

        val (claimStatus, claimed) = claim(kiosk, session, own.id, delegated.id, pending.id, others.id, Long.MAX_VALUE, own.id)
        assertEquals(200, claimStatus, claimed.toString())
        assertEquals(listOf(own.id, delegated.id), claimed["claimed"].map { it["parcelId"].asLong() })
        assertEquals(
            mapOf(pending.id to "INVALID_STATUS", others.id to "NOT_ALLOWED", Long.MAX_VALUE to "NOT_FOUND"),
            claimed["failed"].associate { it["parcelId"].asLong() to it["reason"].textValue() },
        )
        listOf(own, delegated).forEach {
            val saved = parcelOf(it.id)
            assertEquals(ParcelStatus.CLAIMED, saved.status)
            assertEquals(student.id, saved.claimedBy?.id)
        }
        assertEquals(ParcelStatus.ARRIVED, parcelOf(others.id).status)
        assertEquals(listOf(NotificationType.CLAIMED), awaitNotifications(friend, 1))
        assertEquals(0, call(kiosk, "GET", "/parcel/kiosk/claimable", session = session).second["parcels"].size())
    }

    @Test
    fun `수령 QR은 세션을 열 때 폐기되어 다시 쓸 수 없다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val qr = issueQr(student)

        assertEquals(200, scanClaimer(kiosk, qr).first)
        val (status, body) = scanClaimer(newUser(Role.ADMIN, AdminType.KIOSK), qr)

        assertEquals(400, status)
        assertEquals("만료되었거나 유효하지 않은 수령 QR입니다. 앱에서 새 QR을 보여 주세요.", body["message"].textValue())
    }

    @Test
    fun `세션이 없거나 다른 키오스크의 세션이거나 기사 세션이면 조회·회수가 401이고 택배는 그대로다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val otherKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val parcel = newParcel(student, "11")
        val claimerSession = scanClaimer(kiosk, issueQr(student)).second["sessionToken"].textValue()
        val driverSession = scanDriver(otherKiosk, newDriver().qrToken).second["sessionToken"].textValue()

        listOf(kiosk to null, otherKiosk to claimerSession, otherKiosk to driverSession).forEach { (caller, session) ->
            val (listStatus, listed) = call(caller, "GET", "/parcel/kiosk/claimable", session = session)
            assertEquals(401, listStatus, "$session")
            assertEquals("키오스크 세션이 없거나 만료되었습니다. QR을 다시 스캔해 주세요.", listed["message"].textValue())
            assertEquals(401, claim(caller, session, parcel.id).first, "$session")
        }
        assertEquals(ParcelStatus.ARRIVED, parcelOf(parcel.id).status)
        assertNull(parcelOf(parcel.id).claimedBy)
    }

    @Test
    fun `세션을 종료한 뒤에는 회수할 수 없다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val parcel = newParcel(student, "21")
        val session = scanClaimer(kiosk, issueQr(student)).second["sessionToken"].textValue()

        assertEquals(204, call(kiosk, "DELETE", "/parcel/kiosk/session", session = session).first)

        assertEquals(401, claim(kiosk, session, parcel.id).first)
        assertEquals(ParcelStatus.ARRIVED, parcelOf(parcel.id).status)
    }

    @Test
    fun `회수할 택배가 없거나 50개를 넘으면 400이다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val session = scanClaimer(kiosk, issueQr(student)).second["sessionToken"].textValue()

        val (emptyStatus, empty) = claim(kiosk, session)
        assertEquals(400, emptyStatus)
        assertEquals("택배는 1개 이상 50개 이하로 선택해 주세요.", empty["message"].textValue())
        assertEquals(400, claim(kiosk, session, *(1L..51L).toList().toLongArray()).first)
    }

    @Test
    fun `학생생활안전부 관리자는 탈퇴하지 않은 키오스크 계정만 목록으로 본다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val driverAdmin = newUser(Role.ADMIN, AdminType.DRIVER)

        val (status, body) = call(staff, "GET", "/admin/kiosks")

        assertEquals(200, status, body.toString())
        val ids = body["kiosks"].map { it["userId"].asLong() }
        assertTrue(kiosk.id in ids)
        assertTrue(staff.id !in ids && driverAdmin.id !in ids)
        val row = body["kiosks"].single { it["userId"].asLong() == kiosk.id }
        assertEquals(kiosk.name, row["name"].textValue())
        assertEquals(kiosk.email, row["email"].textValue())
    }

    @Test
    fun `키오스크를 비활성화하면 열린 세션이 지워지고 남은 액세스 토큰으로도 인증되지 않는다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val session = scanClaimer(kiosk, issueQr(student)).second["sessionToken"].textValue()

        assertEquals(204, call(staff, "DELETE", "/admin/kiosks/${kiosk.id}").first)

        assertEquals(0L, sessionCountOf(kiosk))
        assertEquals(401, call(kiosk, "GET", "/parcel/kiosk/claimable", session = session).first)
        val (meStatus, me) = call(kiosk, "GET", "/api/users/me")
        assertEquals(401, meStatus)
        assertEquals("로그인이 필요합니다.", me["message"].textValue())
        assertTrue(call(staff, "GET", "/admin/kiosks").second["kiosks"].none { it["userId"].asLong() == kiosk.id })
        val (againStatus, again) = call(staff, "DELETE", "/admin/kiosks/${kiosk.id}")
        assertEquals(404, againStatus)
        assertEquals("키오스크 계정을 찾을 수 없습니다.", again["message"].textValue())
    }

    @Test
    fun `키오스크가 아닌 계정은 이 API로 비활성화할 수 없다`() {
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val otherStaff = newUser(Role.ADMIN, AdminType.STAFF)
        val student = newUser(Role.STUDENT)

        listOf(otherStaff, student).forEach {
            assertEquals(404, call(staff, "DELETE", "/admin/kiosks/${it.id}").first)
        }
        assertEquals(404, call(staff, "DELETE", "/admin/kiosks/${Long.MAX_VALUE}").first)
    }

    @Test
    fun `키오스크 계정 목록·비활성화는 학생생활안전부 관리자만 쓸 수 있다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)

        listOf(newUser(Role.ADMIN, AdminType.DRIVER), kiosk, newUser(Role.TEACHER)).forEach { caller ->
            assertEquals(403, call(caller, "GET", "/admin/kiosks").first, "${caller.role} ${caller.adminType}")
            assertEquals(403, call(caller, "DELETE", "/admin/kiosks/${kiosk.id}").first, "${caller.role} ${caller.adminType}")
        }
        assertEquals(1L, count("select count(u) from User u where u.id = :id and u.withdrawnAt is null", requireNotNull(kiosk.id)))
    }

    @Test
    fun `수령 QR 확인과 조회·회수는 키오스크 계정만 쓸 수 있다`() {
        val student = newUser(Role.STUDENT)
        val qr = issueQr(student)

        listOf(newUser(Role.ADMIN, AdminType.STAFF), student).forEach { caller ->
            assertEquals(403, scanClaimer(caller, qr).first)
            assertEquals(403, call(caller, "GET", "/parcel/kiosk/claimable").first)
            assertEquals(403, claim(caller, null, 1L).first)
        }
        assertEquals(200, scanClaimer(newUser(Role.ADMIN, AdminType.KIOSK), qr).first)
    }

    private fun arrive(kiosk: User, session: String?, vararg invoiceNumbers: String) = call(kiosk, "PATCH", "/parcel/kiosk/arrive", """{"invoiceNumbers":[${invoiceNumbers.joinToString(",") { "\"$it\"" }}],"zone":"C"}""", session)

    private fun arrivedDriverIdOf(id: Long): Long? = tx {
        entityManager.createQuery("select p.arrivedByDriver.id from Parcel p where p.id = :id", java.lang.Long::class.java)
            .setParameter("id", id).resultList.firstOrNull()?.toLong()
    }

    @Test
    fun `기사 세션으로 여러 택배를 도착 처리하면 가져온 기사가 기록되고 실패한 운송장은 건별로 돌려준다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val driver = newDriver()
        val first = newParcel(student, "21", ParcelStatus.PENDING)
        val second = newParcel(student, "22", ParcelStatus.PENDING)
        val claimed = newParcel(student, "23", ParcelStatus.CLAIMED)
        val session = scanDriver(kiosk, driver.qrToken).second["sessionToken"].textValue()

        val (status, body) = arrive(kiosk, session, first.invoiceNumber, second.invoiceNumber, claimed.invoiceNumber, "N${runId}9")

        assertEquals(200, status, body.toString())
        assertEquals(setOf(first.id, second.id), body["arrived"].map { it["id"].asLong() }.toSet())
        assertEquals(setOf("INVALID_STATUS", "NOT_FOUND"), body["failed"].map { it["reason"].textValue() }.toSet())
        listOf(first, second).forEach {
            assertEquals(ParcelStatus.ARRIVED, parcelOf(it.id).status)
            assertEquals(Zone.C, parcelOf(it.id).zone)
            assertEquals(driver.id, arrivedDriverIdOf(it.id))
        }
        assertNull(arrivedDriverIdOf(claimed.id))
        assertEquals(listOf(NotificationType.ARRIVED, NotificationType.ARRIVED), awaitNotifications(student, 2))
    }

    @Test
    fun `세션이 없거나 다른 키오스크의 세션이거나 수령자 세션이면 일괄 도착이 401이고 택배는 그대로다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val otherKiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val student = newUser(Role.STUDENT)
        val parcel = newParcel(student, "24", ParcelStatus.PENDING)
        val driverSession = scanDriver(kiosk, newDriver().qrToken).second["sessionToken"].textValue()
        val claimerSession = scanClaimer(otherKiosk, issueQr(student)).second["sessionToken"].textValue()

        listOf(kiosk to null, otherKiosk to driverSession, otherKiosk to claimerSession).forEach { (caller, session) ->
            val (status, body) = arrive(caller, session, parcel.invoiceNumber)
            assertEquals(401, status, "$session")
            assertEquals("키오스크 세션이 없거나 만료되었습니다. QR을 다시 스캔해 주세요.", body["message"].textValue())
        }
        assertEquals(ParcelStatus.PENDING, parcelOf(parcel.id).status)
    }

    @Test
    fun `키오스크 일괄 도착은 키오스크 계정만 쓸 수 있다`() {
        listOf(newUser(Role.ADMIN, AdminType.STAFF), newUser(Role.ADMIN, AdminType.DRIVER), newUser(Role.STUDENT)).forEach {
            assertEquals(403, arrive(it, null, "123").first, "${it.role} ${it.adminType}")
        }
    }
}
