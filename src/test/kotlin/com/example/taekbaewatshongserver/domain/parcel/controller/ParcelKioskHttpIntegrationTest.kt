package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.chat.entity.ChatBlock
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 실제 서블릿 컨테이너와 MySQL(CI의 mysql:8.0 서비스)로 키오스크 스캔, 개인 수령 QR, 대리 수령인 지정의 권한·상태 전이·알림·동시 요청을 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ParcelKioskHttpIntegrationTest @Autowired constructor(
    private val jwtTokenProvider: JwtTokenProvider,
    private val objectMapper: ObjectMapper,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    @LocalServerPort private val port: Int,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val executor = Executors.newCachedThreadPool()
    private val http = HttpClient.newHttpClient()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null): User = tx {
        User(
            email = "kiosk-$runId-${userIds.size}@gsm.hs.kr",
            name = "키오스크-$runId-${userIds.size}",
            provider = AuthProvider.DATAGSM,
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun newParcel(owner: User, invoiceNumber: String = "K$runId"): Parcel = tx {
        Parcel(
            deliveryCompany = "CJ대한통운",
            invoiceNumber = InvoiceNumber.from(invoiceNumber),
            alias = "운동화",
            owner = entityManager.getReference(User::class.java, owner.id),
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

    private fun scan(user: User, invoiceNumber: String = "K$runId", qrToken: String? = null) = call(
        user,
        "PATCH",
        "/parcel/kiosk/scan",
        objectMapper.writeValueAsString(mapOf("invoiceNumber" to invoiceNumber, "zone" to "B", "claimerQrToken" to qrToken)),
    )

    private fun issueQr(user: User): String {
        val (status, body) = call(user, "POST", "/parcel/claim-qr")
        assertEquals(201, status)
        return body["qrToken"].textValue()
    }

    private fun delegate(owner: User, parcel: Parcel, to: User) = call(owner, "PATCH", "/parcel/${parcel.id}/delegate", """{"userId":${to.id}}""")

    private fun search(user: User, keyword: String): Pair<Int, JsonNode> = call(
        user,
        "GET",
        "/parcel/delegate/candidates?keyword=${URLEncoder.encode(keyword, Charsets.UTF_8)}",
    )

    private fun <T> concurrently(times: Int, block: () -> T): List<T> {
        val start = CountDownLatch(1)
        val requests = (1..times).map {
            executor.submit(
                Callable {
                    start.await()
                    block()
                },
            )
        }
        start.countDown()
        return requests.map { it.get(20, TimeUnit.SECONDS) }
    }

    private fun notificationTypes(owner: User): List<NotificationType> = tx {
        entityManager.createQuery(
            "select n.type from Notification n where n.recipient.id = :id order by n.id",
            NotificationType::class.java,
        ).setParameter("id", owner.id).resultList
    }

    private fun lastMessage(owner: User): String = tx {
        entityManager.createQuery("select n.message from Notification n where n.recipient.id = :id order by n.id desc", String::class.java)
            .setParameter("id", owner.id).setMaxResults(1).singleResult
    }

    // 알림은 커밋 뒤 비동기로 저장된다.
    private fun awaitNotifications(owner: User, count: Int): List<NotificationType> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (notificationTypes(owner).size < count && System.nanoTime() < deadline) Thread.sleep(50)
        return notificationTypes(owner)
    }

    @AfterEach
    fun cleanUp() {
        executor.shutdownNow()
        if (userIds.isEmpty()) return
        tx {
            listOf(
                "delete from Notification n where n.recipient.id in :ids",
                "delete from Parcel p where p.owner.id in :ids",
                "delete from ParcelClaimQr q where q.user.id in :ids",
                "delete from ChatBlock b where b.blocker.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }

    @Test
    fun `주인이 지정한 친구가 자기 QR로 대신 수령하면 가져간 사람이 응답·목록·주인 알림에 남는다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val parcel = newParcel(owner)
        val (delegateStatus, delegated) = delegate(owner, parcel, friend)
        assertEquals(200, delegateStatus)
        assertEquals(friend.name, delegated["delegateName"].textValue())
        awaitNotifications(friend, 1)
        val friendQr = issueQr(friend)

        val (arrivedStatus, arrived) = scan(kiosk, " K-$runId ")
        assertEquals(200, arrivedStatus)
        assertEquals("ARRIVED", arrived["action"].textValue())
        assertEquals("ARRIVED", arrived["parcel"]["status"].textValue())
        assertEquals("B", arrived["parcel"]["zone"].textValue())
        assertEquals(owner.name, arrived["parcel"]["ownerName"].textValue())
        assertEquals(listOf(NotificationType.ARRIVED), awaitNotifications(owner, 1))

        val (requiredStatus, required) = scan(kiosk)
        assertEquals(200, requiredStatus)
        assertEquals("CLAIMER_REQUIRED", required["action"].textValue())
        assertEquals("ARRIVED", required["parcel"]["status"].textValue())

        val (claimedStatus, claimed) = scan(kiosk, qrToken = friendQr)
        assertEquals(200, claimedStatus)
        assertEquals("CLAIMED", claimed["action"].textValue())
        assertEquals("CLAIMED", claimed["parcel"]["status"].textValue())
        assertEquals(friend.name, claimed["parcel"]["claimedByName"].textValue())
        assertEquals(listOf(NotificationType.ARRIVED, NotificationType.CLAIMED), awaitNotifications(owner, 2))

        assertTrue(lastMessage(owner).contains("${friend.name}님이 택배를 대신 수령했습니다."))
        assertEquals(friend.name, call(owner, "GET", "/parcel/me").second["parcels"].single()["claimedByName"].textValue())
        val listed = call(staff, "GET", "/parcel").second["parcels"].single { it["id"].longValue() == parcel.id }
        assertEquals(friend.name, listed["claimedByName"].textValue())

        val (conflictStatus, conflict) = scan(kiosk, qrToken = friendQr)
        assertEquals(409, conflictStatus)
        assertEquals("이미 수령 완료된 택배입니다.", conflict["message"].textValue())
        assertEquals(409, delegate(owner, parcel, friend).first)
        assertEquals(ParcelStatus.CLAIMED, tx { entityManager.find(Parcel::class.java, parcel.id).status })
    }

    @Test
    fun `운송장 번호가 비어 있으면 400, 등록되지 않았으면 404다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)

        listOf("", "- -").forEach {
            val (status, body) = scan(kiosk, it)
            assertEquals(400, status)
            assertEquals("운송장 번호를 입력해 주세요.", body["message"].textValue())
        }
        assertEquals(404, scan(kiosk).first)
    }

    // 빈 값 검사는 요청 DTO가 아니라 서비스의 정규화 한 곳에서 한다. 분실 신고까지 다섯 API 모두 같은 400 문구를 줘야 한다.
    @Test
    fun `등록·도착 처리·수령·분실 신고 API도 운송장 번호가 비면 같은 400 문구를 준다`() {
        val student = newUser(Role.STUDENT)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)

        listOf("", "   ", "-", "–－").forEach { blank ->
            val invoice = objectMapper.writeValueAsString(blank)
            listOf(
                Triple(student, "POST /parcel", """{"deliveryCompany":"CJ대한통운","invoiceNumber":$invoice}"""),
                Triple(staff, "PATCH /parcel/complete", """{"invoiceNumber":$invoice}"""),
                Triple(student, "PATCH /parcel/claim", """{"invoiceNumber":$invoice}"""),
                Triple(student, "POST /report", """{"invoiceNumber":$invoice,"lostEstimatedAt":"2026-12-10T18:00:00","content":"없어요"}"""),
            ).forEach { (user, endpoint, body) ->
                val (method, path) = endpoint.split(" ")
                val (status, response) = call(user, method, path, body)
                assertEquals(400, status, "$method $path '$blank'")
                assertEquals("운송장 번호를 입력해 주세요.", response["message"].textValue(), "$method $path '$blank'")
            }
        }
    }

    @Test
    fun `권한이 없으면 운송장 번호가 비어 있어도 403이 먼저 난다`() {
        val student = newUser(Role.STUDENT)

        assertEquals(403, call(student, "PATCH", "/parcel/complete", """{"invoiceNumber":""}""").first)
        assertEquals(403, scan(student, "").first)
    }

    @Test
    fun `키오스크 스캔은 키오스크와 학생생활안전부 관리자만 할 수 있다`() {
        val owner = newUser(Role.STUDENT)
        newParcel(owner)

        listOf(owner, newUser(Role.TEACHER), newUser(Role.ADMIN, AdminType.DRIVER), newUser(Role.ADMIN)).forEach {
            assertEquals(403, scan(it).first, "${it.role}/${it.adminType}")
        }
        assertEquals(200, scan(newUser(Role.ADMIN, AdminType.STAFF)).first)
        awaitNotifications(owner, 1)
    }

    @Test
    fun `키오스크 계정으로는 다른 관리자 API를 쓸 수 없다`() {
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)

        listOf(
            Triple("GET", "/parcel", "{}"),
            Triple("PATCH", "/parcel/complete", """{"invoiceNumber":"K$runId"}"""),
            Triple("GET", "/parcel/zone", "{}"),
            Triple("PATCH", "/parcel/1/zone", """{"zone":"A"}"""),
            Triple("GET", "/report", "{}"),
            Triple("GET", "/chat/reports", "{}"),
            Triple("POST", "/qr", """{"driverName":"김택배","deliveryCompany":"CJ대한통운"}"""),
            Triple("POST", "/qr/scan", """{"qrToken":"token"}"""),
            Triple("POST", "/admin/invite-codes", """{"adminType":"STAFF"}"""),
            Triple("POST", "/parcel/claim-qr", "{}"),
            Triple("GET", "/parcel/delegate/candidates?keyword=abc", "{}"),
            Triple("GET", "/parcel/delegated", "{}"),
            Triple("PATCH", "/parcel/1/delegate", """{"userId":1}"""),
            Triple("DELETE", "/parcel/1/delegate", "{}"),
            Triple("DELETE", "/parcel/1/delegate/me", "{}"),
        ).forEach { (method, path, body) ->
            assertEquals(403, call(kiosk, method, path, body).first, "$method $path")
        }
    }

    @Test
    fun `주인이 자기 QR로 수령하면 주인이 수령자로 남고 일반 수령 알림이 간다`() {
        val owner = newUser(Role.STUDENT)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        newParcel(owner)
        val qr = issueQr(owner)

        assertEquals("ARRIVED", scan(kiosk).second["action"].textValue())
        assertEquals(1, awaitNotifications(owner, 1).size)
        assertEquals(owner.name, scan(kiosk, qrToken = qr).second["parcel"]["claimedByName"].textValue())
        assertEquals(2, awaitNotifications(owner, 2).size)
        assertTrue(lastMessage(owner).contains("택배 수령이 완료되었습니다."))
    }

    @Test
    fun `수령 QR은 5분짜리이고, 재발급한 이전 QR이나 만료된 QR로는 수령할 수 없다`() {
        val owner = newUser(Role.TEACHER)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        newParcel(owner)

        val first = call(owner, "POST", "/parcel/claim-qr").second
        val oldQr = first["qrToken"].textValue()
        assertTrue(first["qrImageUrl"].textValue().startsWith("data:image/png;base64,"))
        assertEquals(300L, first["expiresInSeconds"].longValue())
        val expiredQr = issueQr(owner)

        scan(kiosk)
        awaitNotifications(owner, 1)
        assertEquals(400, scan(kiosk, qrToken = oldQr).first)
        tx {
            entityManager.createQuery("update ParcelClaimQr q set q.expiresAt = :past where q.user.id = :id")
                .setParameter("past", LocalDateTime.now().minusSeconds(1)).setParameter("id", owner.id).executeUpdate()
        }
        assertEquals(400, scan(kiosk, qrToken = expiredQr).first)
        assertEquals(200, scan(kiosk, qrToken = issueQr(owner)).first)
        awaitNotifications(owner, 2)
    }

    @Test
    fun `수령 QR을 동시에 처음 발급해도 실패하지 않고 하나만 남는다`() {
        val user = newUser(Role.STUDENT)

        val issued = concurrently(6) { issueQr(user) }

        val saved = tx {
            entityManager.createQuery("select q.qrToken from ParcelClaimQr q where q.user.id = :id", String::class.java)
                .setParameter("id", user.id).resultList
        }
        assertTrue(saved.single() in issued)
    }

    @Test
    fun `대리 수령인으로 지정되지 않았거나 바뀌거나 해제된 사람은 가져갈 수 없다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val other = newUser(Role.TEACHER)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val parcel = newParcel(owner)
        val friendQr = issueQr(friend)
        scan(kiosk)
        awaitNotifications(owner, 1)

        val (status, body) = scan(kiosk, qrToken = friendQr)
        assertEquals(403, status)
        assertEquals("택배 주인이나 주인이 지정한 대리 수령인만 가져갈 수 있습니다.", body["message"].textValue())

        assertEquals(200, delegate(owner, parcel, friend).first)
        awaitNotifications(friend, 1)
        assertEquals(200, delegate(owner, parcel, other).first)
        awaitNotifications(other, 1)
        assertEquals(403, scan(kiosk, qrToken = friendQr).first)

        assertEquals(200, delegate(owner, parcel, friend).first)
        assertEquals(204, call(owner, "DELETE", "/parcel/${parcel.id}/delegate").first)
        assertEquals(403, scan(kiosk, qrToken = friendQr).first)
        assertEquals(ParcelStatus.ARRIVED, tx { entityManager.find(Parcel::class.java, parcel.id).status })
    }

    @Test
    fun `지정된 사람은 알림을 한 번 받고 수령하거나 해제될 때까지 부탁받은 택배 목록에서 본다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val parcel = newParcel(owner)
        fun delegated() = call(friend, "GET", "/parcel/delegated").second["parcels"].toList()

        assertTrue(delegated().isEmpty())
        repeat(2) { assertEquals(200, delegate(owner, parcel, friend).first) }

        assertEquals(listOf(NotificationType.DELEGATED), awaitNotifications(friend, 1))
        assertTrue(lastMessage(friend).startsWith("${owner.name}님이 [운동화] 택배의 대리 수령인으로"))
        scan(kiosk)
        awaitNotifications(owner, 1)
        val listed = delegated().single()
        assertEquals(parcel.id, listed["id"].longValue())
        assertEquals(owner.name, listed["ownerName"].textValue())
        assertEquals("B", listed["zone"].textValue())

        call(owner, "DELETE", "/parcel/${parcel.id}/delegate")
        assertTrue(delegated().isEmpty())
        delegate(owner, parcel, friend)
        assertEquals(200, scan(kiosk, qrToken = issueQr(friend)).first)
        assertTrue(delegated().isEmpty())
        awaitNotifications(owner, 2)
    }

    @Test
    fun `지정과 해제를 반복해도 같은 택배의 지정 알림은 한 번만 간다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val other = newUser(Role.STUDENT)
        val parcel = newParcel(owner)

        repeat(5) {
            assertEquals(200, delegate(owner, parcel, friend).first)
            assertEquals(204, call(owner, "DELETE", "/parcel/${parcel.id}/delegate").first)
        }
        assertEquals(200, delegate(owner, parcel, friend).first)
        awaitNotifications(friend, 1)
        delegate(owner, parcel, other)
        awaitNotifications(other, 1)
        delegate(owner, parcel, friend)

        // 뒤늦게 처리되는 비동기 알림까지 기다린 뒤 센다.
        Thread.sleep(1000)
        assertEquals(listOf(NotificationType.DELEGATED), notificationTypes(friend))
    }

    @Test
    fun `수령에 쓴 QR은 폐기되어 다른 택배에 다시 쓸 수 없고, 동시에 써도 하나만 수령된다`() {
        val owner = newUser(Role.STUDENT)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val invoices = listOf("K$runId", "L$runId", "M$runId").onEach { newParcel(owner, it) }
        invoices.forEach { scan(kiosk, it) }
        awaitNotifications(owner, 3)

        val qr = issueQr(owner)
        assertEquals(200, scan(kiosk, invoices[0], qr).first)
        assertEquals(400, scan(kiosk, invoices[1], qr).first)

        val shared = issueQr(owner)
        val start = CountDownLatch(1)
        val claims = invoices.drop(1).map { invoice ->
            executor.submit(
                Callable {
                    start.await()
                    scan(kiosk, invoice, shared).first
                },
            )
        }
        start.countDown()
        assertEquals(listOf(200, 400), claims.map { it.get(20, TimeUnit.SECONDS) }.sorted())
        awaitNotifications(owner, 5)
    }

    @Test
    fun `대리 수령인은 부탁을 스스로 거절할 수 있고, 거절하면 목록에서 빠지고 가져갈 수 없다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        val parcel = newParcel(owner)
        fun decline(user: User, parcelId: Long = parcel.id) = call(user, "DELETE", "/parcel/$parcelId/delegate/me").first

        delegate(owner, parcel, friend)
        awaitNotifications(friend, 1)
        assertEquals(403, decline(owner))
        assertEquals(403, decline(newUser(Role.STUDENT)))
        assertEquals(404, decline(friend, 0))

        assertEquals(204, decline(friend))
        assertEquals(403, decline(friend))
        assertTrue(call(friend, "GET", "/parcel/delegated").second["parcels"].isEmpty)
        assertTrue(call(owner, "GET", "/parcel/me").second["parcels"].single()["delegateName"].isNull)
        scan(kiosk)
        awaitNotifications(owner, 1)
        assertEquals(403, scan(kiosk, qrToken = issueQr(friend)).first)

        delegate(owner, parcel, friend)
        assertEquals(200, scan(kiosk, qrToken = issueQr(friend)).first)
        assertEquals(409, decline(friend))
        awaitNotifications(owner, 2)
    }

    @Test
    fun `대리 수령인은 주인만 정할 수 있고 본인·관리자·없는 사용자는 지정할 수 없다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val parcel = newParcel(owner)

        assertEquals(403, delegate(friend, parcel, friend).first)
        assertEquals(403, call(friend, "DELETE", "/parcel/${parcel.id}/delegate").first)
        assertEquals(400, delegate(owner, parcel, owner).first)
        assertEquals(400, delegate(owner, parcel, newUser(Role.ADMIN, AdminType.STAFF)).first)
        assertEquals(400, call(owner, "PATCH", "/parcel/${parcel.id}/delegate", """{"userId":0}""").first)
        assertEquals(404, call(owner, "PATCH", "/parcel/0/delegate", """{"userId":${friend.id}}""").first)
    }

    @Test
    fun `대리 수령인은 이름 일부나 학번 전체로 찾고 본인·관리자·탈퇴하거나 차단한 사용자는 나오지 않는다`() {
        val owner = newUser(Role.STUDENT)
        val friend = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        newUser(Role.ADMIN, AdminType.STAFF)
        val withdrawn = newUser(Role.STUDENT)
        val studentNumber = "N${runId.take(8)}"
        val blocker = newUser(Role.STUDENT)
        val blocked = newUser(Role.STUDENT)
        tx {
            entityManager.find(User::class.java, friend.id).studentNumber = studentNumber
            entityManager.find(User::class.java, withdrawn.id).withdrawnAt = LocalDateTime.now()
            fun ref(user: User) = entityManager.getReference(User::class.java, user.id)
            entityManager.persist(ChatBlock(blocker = ref(blocker), blocked = ref(owner)))
            entityManager.persist(ChatBlock(blocker = ref(owner), blocked = ref(blocked)))
        }
        fun found(keyword: String) = search(owner, keyword).second["candidates"].map { it["id"].longValue() }

        assertEquals(listOf(friend.id, teacher.id), found(runId))
        assertEquals(listOf(friend.id), found(" $studentNumber "))
        assertFalse(search(owner, studentNumber).second["candidates"].single().has("studentNumber"))
        val parcel = newParcel(owner)
        listOf(blocker, blocked).forEach { assertEquals(400, delegate(owner, parcel, it).first) }
        assertTrue(found(studentNumber.dropLast(1)).isEmpty())
        assertTrue(found("%%").isEmpty())
        assertEquals(400, search(owner, " 김 ").first)
    }

    @Test
    fun `도착 스캔이 동시에 여러 번 전송돼도 수령으로 넘어가지 않고, 수령도 한 번만 처리된다`() {
        val owner = newUser(Role.STUDENT)
        val kiosk = newUser(Role.ADMIN, AdminType.KIOSK)
        newParcel(owner)
        val qr = issueQr(owner)

        val arrivals = concurrently(6) { scan(kiosk) }
        assertEquals(List(5) { "CLAIMER_REQUIRED" } + "ARRIVED", arrivals.map { it.second["action"].textValue() }.sortedDescending())

        val claims = concurrently(6) { scan(kiosk, qrToken = qr) }
        assertEquals(listOf(200, 409, 409, 409, 409, 409), claims.map { it.first }.sorted())

        assertEquals(setOf(NotificationType.ARRIVED, NotificationType.CLAIMED), awaitNotifications(owner, 2).toSet())
        assertEquals(2, notificationTypes(owner).size)
    }
}
