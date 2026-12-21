package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.entity.DevicePlatform
import com.example.taekbaewatshongserver.domain.notification.entity.DeviceToken
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.service.ExpoPushClient
import com.example.taekbaewatshongserver.domain.notification.service.ExpoPushMessage
import com.example.taekbaewatshongserver.domain.notification.service.ExpoPushTicket
import com.example.taekbaewatshongserver.domain.notification.service.NotificationSettingService
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportCreateRequest
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportProgressUpdateRequest
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.service.ReportService
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.after
import org.mockito.Mockito.reset
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 채팅 메시지와 분실 신고 상태 변경이 커밋된 뒤 푸시가 나가는지 확인한다.
 * Expo는 호출하지 않도록 [ExpoPushClient]를 바꿔 끼운다.
 */
@SpringBootTest
@TestPropertySource(properties = ["notification.push.enabled=true"])
class ChatReportPushIntegrationTest @Autowired constructor(
    private val chatService: ChatService,
    private val reportService: ReportService,
    private val notificationSettingService: NotificationSettingService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    @MockBean
    private lateinit var expoPushClient: ExpoPushClient

    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null, withdrawnAt: LocalDateTime? = null): User = tx {
        User(
            email = "push-$runId-${userIds.size}@gsm.hs.kr",
            name = "사용자",
            provider = AuthProvider.DATAGSM,
            providerId = "pid-push-$runId-${userIds.size}",
            role = role,
            withdrawnAt = withdrawnAt,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun tokenOf(user: User): String = "ExponentPushToken[$runId-${user.id}]".also { token ->
        tx { entityManager.persist(DeviceToken(deviceToken = token, platform = DevicePlatform.ANDROID, owner = entityManager.getReference(User::class.java, user.id))) }
    }

    private val sent = CopyOnWriteArrayList<ExpoPushMessage>()

    // 푸시는 커밋 뒤 다른 스레드에서 나간다. Mockito는 호출을 기록한 뒤 응답을 만드므로 verify가 아니라 기록된 메시지를 기다린다.
    private fun sentMessages(): List<ExpoPushMessage> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (sent.isEmpty() && System.nanoTime() < deadline) Thread.sleep(50)
        return sent.toList()
    }

    @BeforeEach
    fun setUp() {
        reset(expoPushClient)
        `when`(expoPushClient.send(anyList())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val messages = invocation.arguments[0] as List<ExpoPushMessage>
            sent += messages
            messages.map { ExpoPushTicket(status = "ok") }
        }
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            val ownRooms = "(select c.id from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids)"
            listOf(
                "delete from Notification n where n.recipient.id in :ids",
                // 새 분실 신고 알림은 이 테스트 밖의 학생생활안전부 관리자에게도 갈 수 있으므로 택배 기준으로도 지운다.
                "delete from Notification n where n.parcel.id in (select p.id from Parcel p where p.owner.id in :ids)",
                "delete from Report r where r.reporter.id in :ids",
                "delete from Parcel p where p.owner.id in :ids",
                "delete from ChatMessage m where m.room.id in $ownRooms",
                "delete from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids",
                "delete from DeviceToken d where d.owner.id in :ids",
                "delete from NotificationSetting s where s.user.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }

    @Test
    fun `채팅 메시지를 보내면 상대의 기기에만 내용 없이 방 ID를 담아 푸시한다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        tokenOf(student)
        val teacherToken = tokenOf(teacher)
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id))).room

        val message = chatService.sendMessage(student, room.id, ChatMessageSendRequest("비밀 이야기"))

        val sent = sentMessages()
        assertEquals(listOf(teacherToken), sent.map { it.to })
        assertEquals("새 메시지가 도착했습니다.", sent.single().body)
        assertEquals(mapOf("type" to "CHAT_MESSAGE", "roomId" to room.id, "messageId" to message.id), sent.single().data)
    }

    @Test
    fun `푸시를 끈 사람에게는 채팅 푸시를 보내지 않는다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        tokenOf(teacher)
        notificationSettingService.updateSetting(teacher, NotificationSettingUpdateRequest(pushEnabled = false))
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id))).room

        chatService.sendMessage(student, room.id, ChatMessageSendRequest("안녕하세요"))

        verify(expoPushClient, after(1500).never()).send(anyList())
    }

    @Test
    fun `푸시 발송이 실패해도 메시지는 저장된다`() {
        val student = newUser(Role.STUDENT)
        val teacher = newUser(Role.TEACHER)
        tokenOf(teacher)
        `when`(expoPushClient.send(anyList())).thenThrow(RuntimeException("Expo 장애"))
        val room = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(teacher.id))).room

        chatService.sendMessage(student, room.id, ChatMessageSendRequest("안녕하세요"))

        verify(expoPushClient, timeout(5000)).send(anyList())
        assertEquals(listOf("안녕하세요"), chatService.getMessages(teacher, room.id, null, null).messages.map { it.content })
    }

    @Test
    fun `분실 신고 처리 상태가 바뀔 때만 신고자에게 알림과 신고 ID를 담은 푸시가 간다`() {
        val student = newUser(Role.STUDENT)
        val token = tokenOf(student)
        val report = tx {
            val parcel = Parcel(deliveryCompany = "CJ", invoiceNumber = InvoiceNumber.from("P$runId"), alias = "운동화", owner = entityManager.getReference(User::class.java, student.id))
                .also { entityManager.persist(it) }
            Report(
                parcel = parcel,
                reporter = entityManager.getReference(User::class.java, student.id),
                lostEstimatedAt = LocalDateTime.now().minusDays(1),
                content = "보관함에 없습니다.",
            ).also { entityManager.persist(it) }
        }

        reportService.updateProgress(report.id, ReportProgressUpdateRequest(ReportProgress.RECEIVED))
        verify(expoPushClient, after(1500).never()).send(anyList())

        reportService.updateProgress(report.id, ReportProgressUpdateRequest(ReportProgress.IN_PROGRESS))

        val sent = sentMessages()
        assertEquals(listOf(token), sent.map { it.to })
        assertEquals("REPORT_PROGRESS_CHANGED", sent.single().data["type"])
        assertEquals(report.id, sent.single().data["reportId"])
        val types = tx {
            entityManager.createQuery("select n.type from Notification n where n.recipient.id = :id", NotificationType::class.java)
                .setParameter("id", student.id).resultList
        }
        assertEquals(listOf(NotificationType.REPORT_PROGRESS_CHANGED), types)
    }

    @Test
    fun `새 분실 신고는 탈퇴하지 않은 학생생활안전부 관리자에게만 알림과 신고 ID를 담은 푸시가 간다`() {
        val student = newUser(Role.STUDENT)
        val staffTokens = listOf(newUser(Role.ADMIN, AdminType.STAFF), newUser(Role.ADMIN, AdminType.STAFF)).map { tokenOf(it) }
        val pushOffStaff = newUser(Role.ADMIN, AdminType.STAFF)
        tokenOf(pushOffStaff)
        notificationSettingService.updateSetting(pushOffStaff, NotificationSettingUpdateRequest(pushEnabled = false))
        val excludedTokens = listOf(
            newUser(Role.ADMIN, AdminType.DRIVER),
            newUser(Role.ADMIN, AdminType.KIOSK),
            newUser(Role.ADMIN, AdminType.STAFF, withdrawnAt = LocalDateTime.now()),
            student,
        ).map { tokenOf(it) }
        tx {
            entityManager.persist(Parcel(deliveryCompany = "CJ", invoiceNumber = InvoiceNumber.from("R$runId"), alias = "운동화", owner = entityManager.getReference(User::class.java, student.id)))
        }

        val report = reportService.createReport(student, ReportCreateRequest("R$runId", LocalDateTime.now().minusDays(1), "보관함에 없습니다."))

        val ownTokens = (staffTokens + excludedTokens).toSet()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (sent.count { it.to in staffTokens } < staffTokens.size && System.nanoTime() < deadline) Thread.sleep(50)
        Thread.sleep(500)
        val ownSent = sent.filter { it.to in ownTokens }
        assertEquals(staffTokens.toSet(), ownSent.map { it.to }.toSet())
        assertEquals(staffTokens.size, ownSent.size)
        ownSent.forEach {
            assertEquals("REPORT_CREATED", it.data["type"])
            assertEquals(report.id, it.data["reportId"])
            assertEquals("[운동화] 새 분실 신고가 접수되었습니다.", it.body)
        }
        val recipientCount = tx {
            entityManager.createQuery(
                "select count(n) from Notification n where n.recipient.id in :ids and n.type = :type",
                Long::class.javaObjectType,
            ).setParameter("ids", userIds).setParameter("type", NotificationType.REPORT_CREATED).singleResult
        }
        assertEquals(3L, recipientCount)
    }
}
