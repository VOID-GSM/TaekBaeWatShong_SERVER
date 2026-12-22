package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.TaekBaeWatShongServerApplication
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelRegisterRequest
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

@SpringBootTest(classes = [TaekBaeWatShongServerApplication::class])
@TestPropertySource(properties = ["notification.push.enabled=false"])
class ParcelRegisterTransactionIntegrationTest @Autowired constructor(
    private val parcelService: ParcelService,
    private val entityManager: EntityManager,
    private val entityManagerFactory: EntityManagerFactory,
    private val dataSource: DataSource,
    private val transactionTemplate: TransactionTemplate,
) {
    @MockBean
    private lateinit var trackingService: SmartTaekbaeTrackingService

    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private lateinit var owner: User

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    @BeforeEach
    fun setUp() {
        owner = tx {
            User(email = "register-$runId@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
                .also { entityManager.persist(it) }
        }
    }

    @AfterEach
    fun cleanUp() {
        tx {
            listOf(
                "delete from notifications where recipient_id = ${owner.id}",
                "delete from parcels where user_id = ${owner.id}",
                "delete from users where id = ${owner.id}",
            ).forEach { entityManager.createNativeQuery(it).executeUpdate() }
        }
    }

    @Test
    fun `외부 배송 조회 중에는 트랜잭션도 EntityManager도 열려 있지 않고 등록 알림은 커밋 뒤에 저장된다`() {
        var resourcesDuringTracking: Map<String, Boolean>? = null
        `when`(trackingService.track(anyString(), anyString())).thenAnswer {
            // EntityManager나 커넥션이 스레드에 묶여 있으면 조회가 끝날 때까지 커넥션을 쥔다.
            resourcesDuringTracking = mapOf(
                "transaction" to TransactionSynchronizationManager.isActualTransactionActive(),
                "entityManager" to TransactionSynchronizationManager.hasResource(entityManagerFactory),
                "connection" to TransactionSynchronizationManager.hasResource(dataSource),
            )
            TrackingResult.Found(DeliveryStage.IN_TRANSIT)
        }

        val response = parcelService.registerParcel(owner, ParcelRegisterRequest("CJ대한통운", "${runId}01"))

        val resources = assertNotNull(resourcesDuringTracking)
        resources.forEach { (name, bound) -> assertFalse(bound, "배송 조회 중 $name 이(가) 열려 있다") }
        assertEquals(DeliveryStage.IN_TRANSIT, response.deliveryStage)
        awaitRegisteredNotification(response.id)
    }

    // 알림은 커밋 뒤 다른 스레드에서 저장된다.
    private fun awaitRegisteredNotification(parcelId: Long) {
        repeat(50) {
            val saved = tx {
                entityManager.createQuery("select n.type from Notification n where n.parcel.id = :id")
                    .setParameter("id", parcelId).resultList.map { it.toString() }
            }
            if (saved.isNotEmpty()) {
                assertEquals(listOf("REGISTERED"), saved)
                return
            }
            Thread.sleep(200)
        }
        error("등록 알림이 저장되지 않았다")
    }
}
