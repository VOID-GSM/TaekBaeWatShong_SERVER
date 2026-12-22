package com.example.taekbaewatshongserver.global.config

import com.example.taekbaewatshongserver.TaekBaeWatShongServerApplication
import com.example.taekbaewatshongserver.domain.auth.service.RefreshTokenService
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
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * open-in-view를 끈 상태로 챗봇 외 기존 API를 실제 HTTP로 부른다.
 * 트랜잭션 밖에서 지연 로딩 연관을 읽는 곳이 있으면 LazyInitializationException으로 500이 난다.
 * 외부 호출(운송장 조회, 푸시)은 설정으로 끈다.
 */
@SpringBootTest(
    // 같은 패키지의 다른 테스트에 @SpringBootConfiguration이 있어 직접 지정한다.
    classes = [TaekBaeWatShongServerApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@TestPropertySource(properties = ["smart-taekbae.api-key=", "notification.push.enabled=false"])
class OpenInViewDisabledIntegrationTest @Autowired constructor(
    private val jwtTokenProvider: JwtTokenProvider,
    private val refreshTokenService: RefreshTokenService,
    private val objectMapper: ObjectMapper,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
    @LocalServerPort private val port: Int,
    @Value("\${spring.jpa.open-in-view}") private val openInView: Boolean,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val http = HttpClient.newHttpClient()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null): User = tx {
        User(
            email = "osiv-$runId-${userIds.size}@gsm.hs.kr",
            name = "지연-$runId-${userIds.size}",
            provider = AuthProvider.DATAGSM,
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun call(user: User, method: String, path: String, body: String? = null): JsonNode {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${jwtTokenProvider.createToken(requireNotNull(user.id), user.email)}")
            .method(method, publisher)
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        assertTrue(response.statusCode() in 200..299, "$method $path → ${response.statusCode()} ${response.body()}")
        return objectMapper.readTree(response.body().ifBlank { "{}" })
    }

    private fun JsonNode.id(): Long = this["id"].asLong()

    // 알림은 커밋 뒤 다른 스레드에서 저장된다.
    private fun awaitNotifications(user: User, count: Int): JsonNode {
        repeat(50) {
            val notifications = call(user, "GET", "/notification")["notifications"]
            if (notifications.size() >= count) return notifications
            Thread.sleep(200)
        }
        error("알림 ${count}건이 저장되지 않았다")
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        val ids = userIds.joinToString(",")
        val rooms = "(select id from chat_rooms where participant_low_id in ($ids) or participant_high_id in ($ids))"
        tx {
            listOf(
                "delete from notifications where recipient_id in ($ids)",
                // 새 분실 신고 알림은 이 테스트 밖의 학생생활안전부 관리자에게도 갈 수 있으므로 택배 기준으로도 지운다.
                "delete from notifications where parcel_id in (select id from parcels where user_id in ($ids))",
                "delete from notification_settings where user_id in ($ids)",
                "delete from reports where user_id in ($ids)",
                "delete from parcels where user_id in ($ids)",
                "delete from chat_message_reports where reporter_id in ($ids)",
                "delete from chat_messages where room_id in $rooms",
                "delete from chat_rooms where participant_low_id in ($ids) or participant_high_id in ($ids)",
                "delete from chat_blocks where blocker_id in ($ids)",
                "delete from refresh_tokens where user_id in ($ids)",
                "delete from users where id in ($ids)",
            ).forEach { entityManager.createNativeQuery(it).executeUpdate() }
        }
    }

    @Test
    fun `택배·알림·분실 신고 API가 지연 로딩 오류 없이 응답한다`() {
        assertFalse(openInView)
        val student = newUser(Role.STUDENT)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val invoice = "INV$runId"

        val parcelId = call(student, "POST", "/parcel", """{"deliveryCompany":"CJ대한통운","invoiceNumber":"$invoice"}""").id()
        call(staff, "PATCH", "/parcel/complete", """{"invoiceNumber":"$invoice","zone":"A"}""")
        call(staff, "PATCH", "/parcel/$parcelId/zone", """{"zone":"B"}""")
        call(staff, "GET", "/parcel")
        call(staff, "GET", "/parcel/zone")
        call(student, "GET", "/parcel/zone/summary")
        call(student, "GET", "/parcel/unclaimed/ranking")
        assertEquals(student.name, call(student, "GET", "/parcel/me")["parcels"][0]["ownerName"].asText())

        val report = """{"invoiceNumber":"$invoice","lostEstimatedAt":"2026-12-10T18:00:00","content":"없어요"}"""
        val reportId = call(student, "POST", "/report", report).id()
        call(staff, "GET", "/report")
        call(staff, "GET", "/report/$reportId")
        call(staff, "PATCH", "/report/$reportId/progress", """{"progress":"IN_PROGRESS"}""")
        call(staff, "POST", "/report/$reportId/chat")
        call(staff, "POST", "/report/$reportId/chat")
        assertEquals(1, call(student, "GET", "/report/me")["reports"].size())

        call(student, "PATCH", "/parcel/claim", """{"invoiceNumber":"$invoice"}""")
        val notifications = awaitNotifications(student, 4)
        call(student, "PATCH", "/notification/${notifications[0].id()}/read")
        call(student, "PATCH", "/notification/settings", """{"pushEnabled":false}""")
        call(student, "GET", "/notification/settings")
    }

    @Test
    fun `채팅·차단·채팅 신고·계정 API가 지연 로딩 오류 없이 응답한다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)

        call(student, "GET", "/chat/partners?keyword=$runId")
        val roomId = call(student, "POST", "/chat/rooms", """{"partnerId":${teacher.id}}""").id()
        val messageId = call(teacher, "POST", "/chat/rooms/$roomId/messages", """{"content":"안녕하세요"}""").id()
        call(student, "GET", "/chat/rooms")
        call(student, "GET", "/chat/rooms/$roomId")
        call(student, "GET", "/chat/rooms/$roomId/messages")
        call(student, "PATCH", "/chat/rooms/$roomId/read")

        val reportId = call(student, "POST", "/chat/messages/$messageId/reports", """{"reason":"OTHER"}""").id()
        call(staff, "GET", "/chat/reports")
        call(staff, "GET", "/chat/reports/$reportId")
        call(staff, "PATCH", "/chat/reports/$reportId", """{"status":"RESOLVED","hideMessage":true}""")

        call(student, "POST", "/chat/blocks", """{"userId":${teacher.id}}""")
        call(student, "POST", "/chat/blocks", """{"userId":${teacher.id}}""")
        assertEquals(1, call(student, "GET", "/chat/blocks")["blocks"].size())
        call(student, "DELETE", "/chat/blocks/${teacher.id}")

        call(student, "GET", "/api/users/me")
        val refreshToken = refreshTokenService.issueOnLogin(student).refreshToken
        val refreshed = call(student, "POST", "/auth/refresh", """{"refreshToken":"$refreshToken"}""")["refreshToken"].asText()
        call(student, "POST", "/auth/logout", """{"refreshToken":"$refreshed"}""")
        call(teacher, "DELETE", "/api/users/me")
        assertTrue(call(student, "GET", "/chat/rooms/$roomId")["partner"]["withdrawn"].asBoolean())
    }
}
