package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.AdditionalAnswers
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 [InvoiceNumberBackfill.backfill]을 돌려 행 단위 커밋, 콜레이션 기준 겹침 판단,
 * 유니크 위반 뒤 계속 진행을 확인한다.
 * `Parcel` 생성자가 운송장 번호를 정규화하므로, 정규화 이전에 저장된 예전 행은 네이티브 INSERT로 그대로 재현한다.
 * 공유 DB라 정리는 다른 테스트의 행도 대상으로 하므로, runId가 들어간 이 테스트의 행만 확인하고 [cleanUp]에서 지운다.
 */
@SpringBootTest
class InvoiceNumberBackfillIntegrationTest @Autowired constructor(
    private val invoiceNumberBackfill: InvoiceNumberBackfill,
    private val parcelRepository: ParcelRepository,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private var ownerId: Long = 0L

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    @BeforeEach
    fun setUp() {
        ownerId = tx {
            User(email = "backfill-$runId@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
                .also { entityManager.persist(it) }
                .id!!
        }
    }

    private fun insertRaw(invoiceNumber: String): Long = tx {
        entityManager.createNativeQuery(
            """
            INSERT INTO parcels (delivery_company, invoice_number, alias, user_id, status, created_at)
            VALUES ('CJ대한통운', :invoiceNumber, '택배', :ownerId, 'PENDING', NOW(6))
            """,
        )
            .setParameter("invoiceNumber", invoiceNumber)
            .setParameter("ownerId", ownerId)
            .executeUpdate()
        (entityManager.createNativeQuery("SELECT LAST_INSERT_ID()").singleResult as Number).toLong()
    }

    private fun invoiceNumberOf(id: Long): String = tx {
        entityManager.createNativeQuery("SELECT invoice_number FROM parcels WHERE id = :id")
            .setParameter("id", id)
            .singleResult as String
    }

    private fun invoiceNumberCollation(): String = tx {
        entityManager.createNativeQuery(
            """
            SELECT COLLATION_NAME FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'parcels' AND COLUMN_NAME = 'invoice_number'
            """,
        ).singleResult as String
    }

    // 공백·대시만으로 된 값도 유니크 제약을 받으므로 runId의 비트를 '-'와 ' '로 옮겨 실행마다 다른 값을 만든다.
    // 끝은 '-'로 두어 PAD SPACE 콜레이션에서도 뒤 공백이 무시돼 겹치지 않게 한다.
    private fun onlySpacesAndDashes(): String = runId
        .flatMap { it.digitToInt(16).toString(2).padStart(4, '0').toList() }
        .joinToString("") { if (it == '1') "-" else " " } + "-"

    @Test
    fun `예전 행은 정규화하고 기존 행과 겹치거나 빈 값이 되는 행은 그대로 둔다`() {
        val legacy = insertRaw("11-$runId")
        val collidingLegacy = insertRaw("22-$runId")
        val existing = insertRaw("22$runId")
        val empty = insertRaw(onlySpacesAndDashes())

        invoiceNumberBackfill.backfill()

        assertEquals("11$runId", invoiceNumberOf(legacy))
        assertEquals("22-$runId", invoiceNumberOf(collidingLegacy))
        assertEquals("22$runId", invoiceNumberOf(existing))
        assertEquals(onlySpacesAndDashes(), invoiceNumberOf(empty))
    }

    @Test
    fun `대소문자만 다른 행끼리도 콜레이션처럼 겹침으로 보고 모두 그대로 둔다`() {
        val collation = invoiceNumberCollation()
        assertTrue(collation.endsWith("_ci"), "parcels.invoice_number 콜레이션이 $collation 이라 이 테스트의 전제(대소문자 무시)가 맞지 않는다.")
        val existing = insertRaw("AB$runId")
        val legacyAgainstExisting = insertRaw("ab-$runId")
        val legacyA = insertRaw("cd-$runId")
        val legacyB = insertRaw("CD $runId")

        invoiceNumberBackfill.backfill()

        assertEquals("AB$runId", invoiceNumberOf(existing))
        assertEquals("ab-$runId", invoiceNumberOf(legacyAgainstExisting))
        assertEquals("cd-$runId", invoiceNumberOf(legacyA))
        assertEquals("CD $runId", invoiceNumberOf(legacyB))
    }

    @Test
    fun `계획을 세운 뒤 같은 번호가 등록돼 한 행이 유니크 위반으로 실패해도 뒤 행은 반영된다`() {
        val failing = insertRaw("ef-$runId")
        val following = insertRaw("gh-$runId")
        assertTrue(failing < following, "실패할 행이 먼저 처리돼야 뒤 행 반영을 확인할 수 있다")

        // 계획이 읽은 직후 다른 요청이 정규화된 번호로 같은 택배를 등록한 상황을 재현한다. 계획은 이 행을 볼 수 없다.
        var registeredMeanwhile = 0L
        val repository = mock(ParcelRepository::class.java, AdditionalAnswers.delegatesTo<ParcelRepository>(parcelRepository))
        doAnswer {
            parcelRepository.findAllInvoiceNumbers().also { registeredMeanwhile = insertRaw("ef$runId") }
        }.`when`(repository).findAllInvoiceNumbers()

        InvoiceNumberBackfill(repository).backfill()

        assertEquals("ef-$runId", invoiceNumberOf(failing))
        assertEquals("ef$runId", invoiceNumberOf(registeredMeanwhile))
        assertEquals("gh$runId", invoiceNumberOf(following))
    }

    @AfterEach
    fun cleanUp() {
        tx {
            entityManager.createNativeQuery("DELETE FROM parcels WHERE user_id = :ownerId").setParameter("ownerId", ownerId).executeUpdate()
            entityManager.createNativeQuery("DELETE FROM users WHERE id = :ownerId").setParameter("ownerId", ownerId).executeUpdate()
        }
    }
}
