package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.TaekBaeWatShongServerApplication
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@SpringBootTest(classes = [TaekBaeWatShongServerApplication::class])
@TestPropertySource(properties = ["smart-taekbae.api-key=", "notification.push.enabled=false"])
class ParcelTrackingIntegrationTest @Autowired constructor(
    private val parcelService: ParcelService,
    private val parcelRepository: ParcelRepository,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private lateinit var owner: User

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newParcel(suffix: String, createdAt: LocalDateTime = LocalDateTime.now()): Parcel = tx {
        Parcel(deliveryCompany = "CJ", invoiceNumber = InvoiceNumber.from("$runId$suffix"), alias = "운동화", owner = owner, createdAt = createdAt)
            .also { entityManager.persist(it) }
    }

    private fun reload(parcel: Parcel): Parcel = parcelRepository.findById(parcel.id).orElseThrow()

    // 알림은 커밋 뒤 다른 스레드에서 저장된다.
    private fun awaitNotifications(parcel: Parcel, types: Set<String>) {
        repeat(50) {
            val saved = tx {
                entityManager.createQuery("select n.type from Notification n where n.parcel.id = :id")
                    .setParameter("id", parcel.id).resultList.map { it.toString() }
            }
            if (saved.size >= types.size) {
                assertEquals(types.sorted(), saved.sorted())
                return
            }
            Thread.sleep(200)
        }
        error("알림 ${types}이 저장되지 않았다")
    }

    @BeforeEach
    fun setUp() {
        owner = tx {
            User(email = "track-$runId@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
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
    fun `자동 도착한 택배를 스캔하면 구역만 배정되고 도착 알림은 한 번만 간다`() {
        val parcel = newParcel("1")

        parcelService.applyDeliveryStage(parcel.id, DeliveryStage.DELIVERED)
        val arrivedAt = assertNotNull(reload(parcel).arrivedAt)
        parcelService.completeParcelScan(ParcelCompleteRequest(parcel.invoiceNumber, Zone.B))

        val saved = reload(parcel)
        assertEquals(ParcelStatus.ARRIVED, saved.status)
        assertEquals(Zone.B, saved.zone)
        assertEquals(arrivedAt, saved.arrivedAt)
        awaitNotifications(parcel, setOf("ARRIVED", "ZONE_ASSIGNED"))
    }

    @Test
    fun `구역을 배정하는 사이 자동 도착해도 도착 처리가 되돌아가지 않는다`() {
        val parcel = newParcel("1")

        tx {
            val stale = parcelRepository.findById(parcel.id).orElseThrow()
            CompletableFuture.runAsync { parcelService.applyDeliveryStage(parcel.id, DeliveryStage.DELIVERED) }.get(10, TimeUnit.SECONDS)
            stale.updateZone(Zone.C)
        }

        val saved = reload(parcel)
        assertEquals(ParcelStatus.ARRIVED, saved.status)
        assertEquals(Zone.C, saved.zone)
        awaitNotifications(parcel, setOf("ARRIVED"))
    }

    @Test
    fun `조회 대상은 최근에 등록한 도착 전 택배뿐이다`() {
        val now = LocalDateTime.now()
        val recent = newParcel("1")
        newParcel("2", createdAt = now.minusDays(31))
        val arrived = newParcel("3")
        parcelService.completeParcelScan(ParcelCompleteRequest(arrived.invoiceNumber))

        val targets = parcelRepository.findAllByStatusAndCreatedAtGreaterThanEqualOrderByIdAsc(ParcelStatus.PENDING, now.minusDays(30))

        assertEquals(listOf(recent.id), targets.filter { it.invoiceNumber.startsWith(runId) }.map { it.id })
        awaitNotifications(arrived, setOf("ARRIVED"))
    }
}
