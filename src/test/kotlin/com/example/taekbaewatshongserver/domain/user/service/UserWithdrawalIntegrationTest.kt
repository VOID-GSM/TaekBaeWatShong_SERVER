package com.example.taekbaewatshongserver.domain.user.service

import com.example.taekbaewatshongserver.domain.admin.entity.AdminInviteCode
import com.example.taekbaewatshongserver.domain.admin.entity.AdminInviteCodeUsage
import com.example.taekbaewatshongserver.domain.auth.entity.RefreshToken
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.driver.entity.DriverScanLog
import com.example.taekbaewatshongserver.domain.notification.entity.DevicePlatform
import com.example.taekbaewatshongserver.domain.notification.entity.DeviceToken
import com.example.taekbaewatshongserver.domain.notification.entity.Notification
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelClaimQr
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.UserException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 탈퇴를 커밋까지 실행해 외래 키 삭제 순서와 JPQL 벌크 삭제를 확인한다.
 * 테스트 트랜잭션으로 감싸지 않아 서비스 트랜잭션이 실제로 커밋되며, 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest
class UserWithdrawalIntegrationTest @Autowired constructor(
    private val userWithdrawalService: UserWithdrawalService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private val driverIds = mutableListOf<Long>()
    private var sequence = 0

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun unique(prefix: String) = "$prefix-$runId-${sequence++}"

    private fun hash64(): String = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "").take(64)

    private fun newUser(role: Role, provider: AuthProvider = AuthProvider.DATAGSM): User = User(
        email = "${unique("user")}@gsm.hs.kr",
        name = "사용자",
        provider = provider,
        providerId = unique("pid"),
        password = "encoded",
        role = role,
        studentNumber = "1101",
    ).also {
        entityManager.persist(it)
        userIds += requireNotNull(it.id)
    }

    private fun newParcel(owner: User, status: ParcelStatus): Parcel = Parcel(
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from(unique("inv")),
        alias = "택배",
        owner = owner,
        status = status,
        arrivedAt = if (status == ParcelStatus.PENDING) null else LocalDateTime.now(),
        claimedAt = if (status == ParcelStatus.CLAIMED) LocalDateTime.now() else null,
    ).also { entityManager.persist(it) }

    private fun newNotification(parcel: Parcel, recipient: User) = Notification(
        type = NotificationType.REGISTERED,
        title = "등록",
        message = "택배가 등록되었습니다.",
        parcel = parcel,
        recipient = recipient,
    ).also { entityManager.persist(it) }

    private fun newRefreshToken(user: User) = RefreshToken(
        tokenHash = hash64(),
        user = user,
        familyId = UUID.randomUUID().toString(),
        expiresAt = LocalDateTime.now().plusDays(30),
    ).also { entityManager.persist(it) }

    private fun newScanLog(scannedBy: User) {
        val driver = Driver(driverName = "기사", deliveryCompany = "CJ대한통운", qrToken = unique("qr"))
        entityManager.persist(driver)
        driverIds += driver.id
        entityManager.persist(DriverScanLog(driver = driver, scannedBy = scannedBy))
    }

    // 필터처럼 트랜잭션 밖에서 읽은(준영속) 계정을 넘긴다.
    private fun detached(id: Long): User = tx { requireNotNull(entityManager.find(User::class.java, id)) }

    private fun count(jpql: String, id: Long): Long = tx {
        entityManager.createQuery(jpql, Long::class.javaObjectType).setParameter("id", id).singleResult
    }

    @Test
    fun `학생이 탈퇴하면 본인 기록만 지우고 채팅·운영 기록과 상대의 신고는 남긴 채 계정을 익명화해 커밋한다`() {
        data class Fixture(val studentId: Long, val partnerId: Long, val roomId: Long, val partnerReportId: Long)

        val fixture = tx {
            val student = newUser(Role.STUDENT)
            val partner = newUser(Role.TEACHER)

            val pending = newParcel(student, ParcelStatus.PENDING)
            val claimed = newParcel(student, ParcelStatus.CLAIMED)
            newNotification(pending, student)
            entityManager.persist(NotificationSetting(user = student))
            entityManager.persist(DeviceToken(deviceToken = unique("ExponentPushToken[x]"), platform = DevicePlatform.ANDROID, owner = student))
            newRefreshToken(student)

            val room = ChatRoom.of(ChatRoomType.CLIENT, student, partner)
            entityManager.persist(room)
            entityManager.persist(ChatMessage(room = room, sender = student, content = "안녕하세요"))
            entityManager.persist(ChatMessage(room = room, sender = partner, content = "네 안녕하세요"))

            entityManager.persist(
                Report(parcel = claimed, reporter = student, lostEstimatedAt = LocalDateTime.now(), content = "분실", chatRoom = room),
            )
            val partnerParcel = newParcel(partner, ParcelStatus.CLAIMED)
            partnerParcel.claimedBy = student
            newParcel(partner, ParcelStatus.ARRIVED).delegate = student
            entityManager.persist(ParcelClaimQr(user = student, qrToken = unique("claim-qr"), expiresAt = LocalDateTime.now().plusMinutes(5)))
            newNotification(partnerParcel, partner)
            val partnerReport = Report(
                parcel = partnerParcel,
                reporter = partner,
                lostEstimatedAt = LocalDateTime.now(),
                content = "상대 분실 신고",
                chatRoom = room,
            )
            entityManager.persist(partnerReport)

            newScanLog(student)

            Fixture(requireNotNull(student.id), requireNotNull(partner.id), room.id, partnerReport.id)
        }

        userWithdrawalService.withdraw(detached(fixture.studentId))

        val id = fixture.studentId
        assertEquals(0L, count("select count(p) from Parcel p where p.owner.id = :id", id))
        assertEquals(0L, count("select count(n) from Notification n where n.recipient.id = :id", id))
        assertEquals(0L, count("select count(s) from NotificationSetting s where s.user.id = :id", id))
        assertEquals(0L, count("select count(d) from DeviceToken d where d.owner.id = :id", id))
        assertEquals(0L, count("select count(t) from RefreshToken t where t.user.id = :id", id))
        assertEquals(0L, count("select count(r) from Report r where r.reporter.id = :id", id))
        assertEquals(0L, count("select count(p) from Parcel p where p.delegate.id = :id", id))
        assertEquals(0L, count("select count(q) from ParcelClaimQr q where q.user.id = :id", id))
        // 남의 택배를 대신 수령한 기록은 남고, 이름만 "탈퇴한 사용자"로 보인다.
        assertEquals(1L, count("select count(p) from Parcel p where p.claimedBy.id = :id", id))

        assertEquals(1L, count("select count(c) from ChatRoom c where c.id = :id", fixture.roomId))
        assertEquals(2L, count("select count(m) from ChatMessage m where m.room.id = :id", fixture.roomId))
        assertEquals(1L, count("select count(m) from ChatMessage m where m.sender.id = :id", id))
        assertEquals(1L, count("select count(l) from DriverScanLog l where l.scannedBy.id = :id", id))

        assertEquals(1L, count("select count(r) from Report r where r.id = :id and r.chatRoom is not null", fixture.partnerReportId))
        assertEquals(2L, count("select count(p) from Parcel p where p.owner.id = :id", fixture.partnerId))
        assertEquals(1L, count("select count(n) from Notification n where n.recipient.id = :id", fixture.partnerId))
        assertFalse(detached(fixture.partnerId).isWithdrawn)

        val withdrawn = detached(id)
        assertNotNull(withdrawn.withdrawnAt)
        assertEquals(User.WITHDRAWN_NAME, withdrawn.name)
        assertEquals("withdrawn-$id@withdrawn.invalid", withdrawn.email)
        assertNull(withdrawn.password)
        assertNull(withdrawn.providerId)
        assertNull(withdrawn.studentNumber)
    }

    @Test
    fun `다른 활성 관리자가 있으면 관리자도 탈퇴하고 초대 코드 발급·사용 기록과 QR 스캔 기록은 남는다`() {
        data class Fixture(val adminId: Long, val otherAdminId: Long, val issuedCodeId: Long)

        val fixture = tx {
            val admin = newUser(Role.ADMIN, AuthProvider.GOOGLE)
            val otherAdmin = newUser(Role.ADMIN, AuthProvider.GOOGLE)

            val issued = AdminInviteCode(codeHash = hash64(), createdBy = admin, expiresAt = LocalDateTime.now().plusDays(1), maxUses = 1, adminType = AdminType.STAFF)
            entityManager.persist(issued)
            entityManager.persist(AdminInviteCodeUsage(inviteCode = issued, usedBy = otherAdmin))
            val received = AdminInviteCode(codeHash = hash64(), createdBy = otherAdmin, expiresAt = LocalDateTime.now().plusDays(1), maxUses = 1, adminType = AdminType.STAFF)
            entityManager.persist(received)
            entityManager.persist(AdminInviteCodeUsage(inviteCode = received, usedBy = admin))

            newScanLog(admin)
            newRefreshToken(admin)
            newParcel(admin, ParcelStatus.PENDING)

            Fixture(requireNotNull(admin.id), requireNotNull(otherAdmin.id), issued.id)
        }

        userWithdrawalService.withdraw(detached(fixture.adminId))

        val id = fixture.adminId
        assertTrue(detached(id).isWithdrawn)
        assertFalse(detached(fixture.otherAdminId).isWithdrawn)
        assertEquals(0L, count("select count(t) from RefreshToken t where t.user.id = :id", id))
        assertEquals(0L, count("select count(p) from Parcel p where p.owner.id = :id", id))
        assertEquals(1L, count("select count(c) from AdminInviteCode c where c.id = :id", fixture.issuedCodeId))
        assertEquals(1L, count("select count(u) from AdminInviteCodeUsage u where u.usedBy.id = :id", id))
        assertEquals(1L, count("select count(l) from DriverScanLog l where l.scannedBy.id = :id", id))
    }

    @Test
    fun `도착한 택배가 있으면 탈퇴가 막히고 아무것도 바뀌지 않는다`() {
        val studentId = tx {
            val student = newUser(Role.STUDENT)
            newParcel(student, ParcelStatus.ARRIVED)
            newParcel(student, ParcelStatus.PENDING)
            newRefreshToken(student)
            requireNotNull(student.id)
        }

        assertFailsWith<UserException.HasArrivedParcel> { userWithdrawalService.withdraw(detached(studentId)) }

        assertFalse(detached(studentId).isWithdrawn)
        assertEquals(2L, count("select count(p) from Parcel p where p.owner.id = :id", studentId))
        assertEquals(1L, count("select count(t) from RefreshToken t where t.user.id = :id", studentId))
    }

    @Test
    fun `상대가 이미 탈퇴한 채팅방은 메시지와 함께 지우고 신고 연결만 끊으며 상대가 활성인 방은 남긴다`() {
        data class Fixture(
            val studentId: Long,
            val partnerId: Long,
            val sharedRoomId: Long,
            val activeRoomId: Long,
            val otherReportId: Long,
        )

        val fixture = tx {
            val student = newUser(Role.STUDENT)
            val partner = newUser(Role.TEACHER)
            val activePartner = newUser(Role.TEACHER)

            val shared = ChatRoom.of(ChatRoomType.CLIENT, student, partner)
            entityManager.persist(shared)
            entityManager.persist(ChatMessage(room = shared, sender = student, content = "안녕하세요"))
            entityManager.persist(ChatMessage(room = shared, sender = partner, content = "네 안녕하세요"))
            val active = ChatRoom.of(ChatRoomType.CLIENT, student, activePartner)
            entityManager.persist(active)
            entityManager.persist(ChatMessage(room = active, sender = student, content = "남는 대화"))

            // 두 참여자의 신고가 아니어도 방을 가리킬 수 있다고 보고, 신고는 남기고 연결만 끊는지 확인한다.
            val otherParcel = newParcel(activePartner, ParcelStatus.CLAIMED)
            val otherReport = Report(
                parcel = otherParcel,
                reporter = activePartner,
                lostEstimatedAt = LocalDateTime.now(),
                content = "다른 신고",
                chatRoom = shared,
            )
            entityManager.persist(otherReport)

            Fixture(requireNotNull(student.id), requireNotNull(partner.id), shared.id, active.id, otherReport.id)
        }

        userWithdrawalService.withdraw(detached(fixture.partnerId))
        // 먼저 탈퇴한 쪽에서는 상대가 활성이라 방이 남는다.
        assertEquals(1L, count("select count(c) from ChatRoom c where c.id = :id", fixture.sharedRoomId))

        userWithdrawalService.withdraw(detached(fixture.studentId))

        assertEquals(0L, count("select count(c) from ChatRoom c where c.id = :id", fixture.sharedRoomId))
        assertEquals(0L, count("select count(m) from ChatMessage m where m.room.id = :id", fixture.sharedRoomId))
        assertEquals(1L, count("select count(r) from Report r where r.id = :id and r.chatRoom is null", fixture.otherReportId))
        assertEquals(1L, count("select count(c) from ChatRoom c where c.id = :id", fixture.activeRoomId))
        assertEquals(1L, count("select count(m) from ChatMessage m where m.room.id = :id", fixture.activeRoomId))
    }

    @Test
    fun `두 참여자가 동시에 탈퇴해도 채팅방과 메시지가 남지 않는다`() {
        repeat(5) {
            data class Fixture(val firstId: Long, val secondId: Long, val roomId: Long)

            val fixture = tx {
                val first = newUser(Role.STUDENT)
                val second = newUser(Role.TEACHER)
                val room = ChatRoom.of(ChatRoomType.CLIENT, first, second)
                entityManager.persist(room)
                entityManager.persist(ChatMessage(room = room, sender = first, content = "안녕하세요"))
                entityManager.persist(ChatMessage(room = room, sender = second, content = "네 안녕하세요"))
                Fixture(requireNotNull(first.id), requireNotNull(second.id), room.id)
            }
            val users = listOf(detached(fixture.firstId), detached(fixture.secondId))

            val ready = CountDownLatch(users.size)
            val start = CountDownLatch(1)
            val executor = Executors.newFixedThreadPool(users.size)
            try {
                val futures = users.map { user ->
                    executor.submit {
                        ready.countDown()
                        start.await()
                        userWithdrawalService.withdraw(user)
                    }
                }
                ready.await(5, TimeUnit.SECONDS)
                start.countDown()
                futures.forEach { it.get(30, TimeUnit.SECONDS) }
            } finally {
                executor.shutdownNow()
            }

            assertTrue(detached(fixture.firstId).isWithdrawn)
            assertTrue(detached(fixture.secondId).isWithdrawn)
            assertEquals(0L, count("select count(c) from ChatRoom c where c.id = :id", fixture.roomId))
            assertEquals(0L, count("select count(m) from ChatMessage m where m.room.id = :id", fixture.roomId))
        }
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty() && driverIds.isEmpty()) return
        tx {
            val ownParcels = "(select p.id from Parcel p where p.owner.id in :ids)"
            val ownRooms = "(select c.id from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids)"
            val ownCodes = "(select c.id from AdminInviteCode c where c.createdBy.id in :ids)"
            listOf(
                "delete from ChatMessage m where m.room.id in $ownRooms or m.sender.id in :ids",
                "delete from Report r where r.reporter.id in :ids or r.parcel.id in $ownParcels or r.chatRoom.id in $ownRooms",
                "delete from Notification n where n.recipient.id in :ids or n.parcel.id in $ownParcels",
                "delete from Parcel p where p.owner.id in :ids",
                "delete from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids",
                "delete from DriverScanLog l where l.scannedBy.id in :ids",
                "delete from AdminInviteCodeUsage u where u.usedBy.id in :ids or u.inviteCode.id in $ownCodes",
                "delete from AdminInviteCode c where c.createdBy.id in :ids",
                "delete from NotificationSetting s where s.user.id in :ids",
                "delete from DeviceToken d where d.owner.id in :ids",
                "delete from RefreshToken t where t.user.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds.ifEmpty { listOf(-1L) }).executeUpdate() }
            if (driverIds.isNotEmpty()) {
                entityManager.createQuery("delete from Driver d where d.id in :ids").setParameter("ids", driverIds).executeUpdate()
            }
        }
    }
}
