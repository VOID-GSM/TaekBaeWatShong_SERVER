package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatRoomCreateRequest
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 관리자 유형에 따른 채팅 상대·채팅방 노출을 확인한다.
 * users.admin_type 컬럼이 ddl-auto로 추가되고 쿼리의 enum 비교가 실제로 동작하는지도 함께 확인한다.
 */
@SpringBootTest
class ChatAdminTypeIntegrationTest @Autowired constructor(
    private val chatService: ChatService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()
    private var sequence = 0

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(role: Role, adminType: AdminType? = null): User = tx {
        User(
            email = "admin-type-$runId-${sequence++}@gsm.hs.kr",
            name = "유형-$runId-$sequence",
            provider = AuthProvider.DATAGSM,
            providerId = "pid-admin-type-$runId-$sequence",
            role = role,
            adminType = adminType,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    // 관리자 유형을 구분하기 전에 택배기사와 연결된 문의 방을 흉내 낸다.
    private fun legacyRoom(user: User, partner: User): Long = tx {
        val room = ChatRoom.of(ChatRoomType.STAFF, entityManager.merge(user), entityManager.merge(partner))
        entityManager.persist(room)
        entityManager.persist(ChatMessage(room = room, sender = entityManager.merge(user), content = "택배 문의입니다"))
        room.id
    }

    @Test
    fun `학생의 채팅 상대에는 학생생활안전부 관리자만 나오고 택배기사·키오스크·유형 미지정 관리자는 빠진다`() {
        val student = newUser(Role.STUDENT)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        newUser(Role.ADMIN, AdminType.DRIVER)
        newUser(Role.ADMIN, AdminType.KIOSK)
        newUser(Role.ADMIN)

        val partners = chatService.getPartners(student, runId, null, null).partners

        assertEquals(listOf(staff.id), partners.map { it.id })
        assertEquals(AdminType.STAFF, partners.single().adminType)
    }

    @Test
    fun `택배기사와 키오스크는 채팅 상대가 없고 학생과 방을 만들 수 없다`() {
        val student = newUser(Role.STUDENT)

        for (adminType in listOf(AdminType.DRIVER, AdminType.KIOSK)) {
            val admin = newUser(Role.ADMIN, adminType)

            assertTrue(chatService.getPartners(admin, runId, null, null).partners.isEmpty())
            assertFailsWith<ChatException.NotAllowed> {
                chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(admin.id)))
            }
            assertFailsWith<ChatException.NotAllowed> {
                chatService.createOrGetRoom(admin, ChatRoomCreateRequest(partnerId = requireNotNull(student.id)))
            }
        }
    }

    @Test
    fun `택배기사와 연결된 기존 문의 방은 양쪽 목록에서 빠지고 열거나 메시지를 보낼 수 없다`() {
        val student = newUser(Role.STUDENT)
        val driver = newUser(Role.ADMIN, AdminType.DRIVER)
        val staff = newUser(Role.ADMIN, AdminType.STAFF)
        val legacyRoomId = legacyRoom(student, driver)
        val staffRoom = chatService.createOrGetRoom(student, ChatRoomCreateRequest(partnerId = requireNotNull(staff.id))).room

        assertEquals(listOf(staffRoom.id), chatService.getMyRooms(student).rooms.map { it.id })
        assertTrue(chatService.getMyRooms(driver).rooms.isEmpty())

        for (viewer in listOf(student, driver)) {
            assertFailsWith<ChatException.NotAllowed> { chatService.getRoom(viewer, legacyRoomId) }
            assertFailsWith<ChatException.NotAllowed> { chatService.getMessages(viewer, legacyRoomId, null, null) }
            assertFailsWith<ChatException.NotAllowed> { chatService.markAsRead(viewer, legacyRoomId) }
            assertFailsWith<ChatException.NotAllowed> {
                chatService.sendMessage(viewer, legacyRoomId, ChatMessageSendRequest("안녕하세요"))
            }
        }
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            val ownRooms = "(select c.id from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids)"
            listOf(
                "delete from ChatMessage m where m.room.id in $ownRooms",
                "delete from ChatRoom c where c.participantLow.id in :ids or c.participantHigh.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }
}
