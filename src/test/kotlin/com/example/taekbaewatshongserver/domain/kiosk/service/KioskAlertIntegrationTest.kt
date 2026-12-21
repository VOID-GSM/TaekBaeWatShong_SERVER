package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlert
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskAlertImage
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockMultipartFile
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 BLOB 컬럼 타입, 2MB 왕복, 목록 정렬·보관 필터, 만료 일괄 삭제 순서를 확인한다.
 * 서비스 트랜잭션이 실제로 커밋되며, 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest(properties = ["kiosk.alert.cleanup-cron=-"])
class KioskAlertIntegrationTest @Autowired constructor(
    private val kioskAlertService: KioskAlertService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val alertIds = mutableListOf<Long>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun jpegOf(size: Int): ByteArray = ByteArray(size) { (it % 251).toByte() }.also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
        it[2] = 0xFF.toByte()
    }

    // 업로드 검증(7일 초과 과거 거부)을 거치지 않고 만료된 기록을 만들기 위해 직접 저장한다.
    private fun persistAlert(occurredAt: LocalDateTime, withImage: Boolean = true): Long = tx {
        val alert = KioskAlert(occurredAt = occurredAt)
        entityManager.persist(alert)
        if (withImage) entityManager.persist(KioskAlertImage(alert = alert, imageData = jpegOf(32)))
        alert.id.also { alertIds += it }
    }

    private fun alertExists(id: Long): Boolean = tx { entityManager.find(KioskAlert::class.java, id) != null }

    private fun imageCountOf(id: Long): Long = tx {
        entityManager.createQuery("select count(i) from KioskAlertImage i where i.alert.id = :id", Long::class.javaObjectType)
            .setParameter("id", id)
            .singleResult
    }

    @AfterEach
    fun cleanUp() {
        if (alertIds.isEmpty()) return
        tx {
            entityManager.createQuery("delete from KioskAlertImage i where i.alert.id in :ids").setParameter("ids", alertIds).executeUpdate()
            entityManager.createQuery("delete from KioskAlert a where a.id in :ids").setParameter("ids", alertIds).executeUpdate()
        }
    }

    @Test
    fun `사진 컬럼은 2MB를 담을 수 있는 MEDIUMBLOB으로 만들어진다`() {
        val dataType = tx {
            entityManager.createNativeQuery(
                """
                select data_type from information_schema.columns
                where table_schema = database() and table_name = 'kiosk_alert_images' and column_name = 'image_data'
                """,
            ).singleResult as String
        }

        assertEquals("mediumblob", dataType.lowercase())
    }

    @Test
    fun `2MB 사진을 올리면 같은 바이트를 그대로 돌려받는다`() {
        val bytes = jpegOf(KioskAlertImage.MAX_BYTES)
        val occurredAt = LocalDateTime.now().minusMinutes(1).withNano(0)

        val id = kioskAlertService.createAlert(MockMultipartFile("image", "a.jpg", "image/jpeg", bytes), occurredAt.toString()).alert.id
        alertIds += id

        assertContentEquals(bytes, kioskAlertService.getAlertImage(id))
    }

    @Test
    fun `목록은 occurredAt 내림차순, 같으면 id 내림차순이고 7일 지난 기록은 빠진다`() {
        val base = LocalDateTime.now().minusHours(1).withNano(0)
        val older = persistAlert(base.minusHours(2))
        val sameTimeFirst = persistAlert(base)
        val sameTimeSecond = persistAlert(base)
        val expired = persistAlert(LocalDateTime.now().minusDays(8))

        val ids = kioskAlertService.getAlerts().alerts.map { it.id }.filter { it in alertIds }

        assertEquals(listOf(sameTimeSecond, sameTimeFirst, older), ids)
        assertFalse(expired in ids)
    }

    @Test
    fun `만료 삭제는 7일 지난 기록과 그 사진만 지우고 나머지는 남긴다`() {
        val now = LocalDateTime.now()
        val expired = persistAlert(now.minusDays(8))
        val expiredWithoutImage = persistAlert(now.minusDays(7).minusMinutes(1), withImage = false)
        val kept = persistAlert(now.minusDays(6))
        val expiredTotal = tx {
            entityManager.createQuery("select count(a) from KioskAlert a where a.occurredAt < :cutoff", Long::class.javaObjectType)
                .setParameter("cutoff", KioskAlert.retentionCutoff(now))
                .singleResult
        }

        val deleted = kioskAlertService.deleteExpiredAlerts(now)

        assertEquals(expiredTotal, deleted.toLong())
        assertTrue(deleted >= 2)
        assertFalse(alertExists(expired))
        assertFalse(alertExists(expiredWithoutImage))
        assertEquals(0L, imageCountOf(expired))
        assertTrue(alertExists(kept))
        assertEquals(1L, imageCountOf(kept))
        assertNotNull(kioskAlertService.getAlertImage(kept))
    }
}
