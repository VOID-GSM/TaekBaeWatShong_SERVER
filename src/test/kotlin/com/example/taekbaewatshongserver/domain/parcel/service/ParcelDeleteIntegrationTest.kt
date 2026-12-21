package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.TaekBaeWatShongServerApplication
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelRegisterRequest
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ParcelException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@SpringBootTest(classes = [TaekBaeWatShongServerApplication::class])
@TestPropertySource(properties = ["smart-taekbae.api-key=", "notification.push.enabled=false"])
class ParcelDeleteIntegrationTest @Autowired constructor(
    private val parcelService: ParcelService,
    private val parcelEditService: ParcelEditService,
    private val parcelRepository: ParcelRepository,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private lateinit var wrongOwner: User
    private lateinit var realOwner: User

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(tag: String): User = tx {
        User(email = "delete-$tag-$runId@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
            .also { entityManager.persist(it) }
    }

    private fun notificationCount(parcelId: Long): Long = tx {
        entityManager.createQuery("select count(n) from Notification n where n.parcel.id = :id", java.lang.Long::class.java)
            .setParameter("id", parcelId).singleResult.toLong()
    }

    // 알림은 커밋 뒤 다른 스레드에서 저장된다. 정리하다 늦게 저장되는 알림과 겹치지 않도록 생길 알림을 모두 기다린다.
    private fun awaitNotifications(parcelId: Long, vararg types: NotificationType) {
        repeat(50) {
            val saved = tx {
                entityManager.createQuery("select n.type from Notification n where n.parcel.id = :id", NotificationType::class.java)
                    .setParameter("id", parcelId).resultList.toSet()
            }
            if (saved.containsAll(types.toSet())) return
            Thread.sleep(200)
        }
        error("알림 ${types.toList()}이 저장되지 않았다")
    }

    @BeforeEach
    fun setUp() {
        wrongOwner = newUser("wrong")
        realOwner = newUser("real")
    }

    @AfterEach
    fun cleanUp() {
        tx {
            listOf(wrongOwner, realOwner).forEach { user ->
                listOf(
                    "delete from notifications where recipient_id = ${user.id}",
                    "delete from parcels where user_id = ${user.id}",
                    "delete from users where id = ${user.id}",
                ).forEach { entityManager.createNativeQuery(it).executeUpdate() }
            }
        }
    }

    @Test
    fun `알림이 있는 택배를 삭제하면 다른 사용자가 같은 운송장 번호로 등록할 수 있다`() {
        val invoiceNumber = "$runId-1"
        val registered = parcelService.registerParcel(wrongOwner, ParcelRegisterRequest("CJ대한통운", invoiceNumber))
        awaitNotifications(registered.id, NotificationType.REGISTERED)

        assertThrows<ParcelException.Conflict> { parcelService.registerParcel(realOwner, ParcelRegisterRequest("CJ대한통운", invoiceNumber)) }

        parcelEditService.deleteParcel(wrongOwner, registered.id)

        assertFalse(parcelRepository.existsById(registered.id))
        assertEquals(0L, notificationCount(registered.id))
        val reRegistered = parcelService.registerParcel(realOwner, ParcelRegisterRequest("CJ대한통운", invoiceNumber))
        assertEquals(realOwner.id, parcelRepository.findById(reRegistered.id).orElseThrow().owner.id)
        awaitNotifications(reRegistered.id, NotificationType.REGISTERED)
    }

    @Test
    fun `도착한 택배는 삭제되지 않고 알림도 남는다`() {
        val registered = parcelService.registerParcel(wrongOwner, ParcelRegisterRequest("CJ대한통운", "$runId-2"))
        parcelService.completeParcelScan(ParcelCompleteRequest(registered.invoiceNumber))
        awaitNotifications(registered.id, NotificationType.REGISTERED, NotificationType.ARRIVED)

        assertThrows<ParcelException.InvalidStatus> { parcelEditService.deleteParcel(wrongOwner, registered.id) }

        assertTrue(parcelRepository.existsById(registered.id))
        assertTrue(notificationCount(registered.id) > 0)
    }
}
