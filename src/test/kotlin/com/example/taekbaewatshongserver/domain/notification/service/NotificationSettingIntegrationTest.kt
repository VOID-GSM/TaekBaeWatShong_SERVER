package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 upsert 네이티브 쿼리의 컬럼 이름과 동시 첫 저장을 확인한다.
 * 서비스 트랜잭션이 실제로 커밋되며, 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest
class NotificationSettingIntegrationTest @Autowired constructor(
    private val notificationSettingService: NotificationSettingService,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun newUser(): User = tx {
        User(
            email = "setting-$runId-${userIds.size}@gsm.hs.kr",
            name = "사용자",
            provider = AuthProvider.DATAGSM,
            providerId = "setting-$runId-${userIds.size}",
            role = Role.STUDENT,
        ).also {
            entityManager.persist(it)
            userIds += requireNotNull(it.id)
        }
    }

    private fun rowsOf(user: User): List<NotificationSetting> = tx {
        entityManager.createQuery("select s from NotificationSetting s where s.user.id = :userId", NotificationSetting::class.java)
            .setParameter("userId", user.id)
            .resultList
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            entityManager.createQuery("delete from NotificationSetting s where s.user.id in :ids").setParameter("ids", userIds).executeUpdate()
            entityManager.createQuery("delete from User u where u.id in :ids").setParameter("ids", userIds).executeUpdate()
        }
    }

    @Test
    fun `처음 저장하면 행을 만들고 다시 바꾸면 같은 행을 고친다`() {
        val user = newUser()

        notificationSettingService.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = false))
        assertFalse(rowsOf(user).single().pushEnabled)
        assertFalse(notificationSettingService.isPushEnabled(user.id!!))

        notificationSettingService.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = true))
        assertTrue(rowsOf(user).single().pushEnabled)
        assertTrue(notificationSettingService.isPushEnabled(user.id!!))
    }

    @Test
    fun `같은 사용자의 첫 저장이 동시에 와도 실패 없이 한 행만 남는다`() {
        val user = newUser()
        val threads = 4
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(threads)

        val futures = (1..threads).map {
            executor.submit {
                ready.countDown()
                start.await()
                notificationSettingService.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = false))
            }
        }
        ready.await(5, TimeUnit.SECONDS)
        start.countDown()
        futures.forEach { it.get(10, TimeUnit.SECONDS) }
        executor.shutdown()

        assertEquals(1, rowsOf(user).size)
        assertFalse(rowsOf(user).single().pushEnabled)
    }
}
