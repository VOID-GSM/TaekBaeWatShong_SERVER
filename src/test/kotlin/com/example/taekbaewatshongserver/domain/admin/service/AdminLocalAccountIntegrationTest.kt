package com.example.taekbaewatshongserver.domain.admin.service

import com.example.taekbaewatshongserver.domain.auth.entity.RefreshToken
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 실제 MySQL(CI의 mysql:8.0 서비스)에서 LOCAL 계정 비활성화를 커밋까지 실행해,
 * 같은 이메일로 새 계정을 만들 수 있게 되는지(이메일 유일 제약) 확인한다. 만든 데이터는 [cleanUp]에서 지운다.
 */
@SpringBootTest
class AdminLocalAccountIntegrationTest @Autowired constructor(
    private val adminLocalAccountService: AdminLocalAccountService,
    private val userRepository: UserRepository,
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
) {
    private val runId = UUID.randomUUID().toString().replace("-", "").take(12)
    private val userIds = mutableListOf<Long>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> tx(block: () -> T): T = transactionTemplate.execute { block() } as T

    private fun persist(user: User): User = user.also {
        entityManager.persist(it)
        userIds += requireNotNull(it.id)
    }

    @Test
    fun `비활성화한 LOCAL 계정의 이메일로 소셜 계정을 새로 만들 수 있고 refresh token은 지워진다`() {
        val email = "local-$runId@gsm.hs.kr"
        val (staff, localId) = tx {
            val staff = persist(User(email = "staff-$runId@gsm.hs.kr", name = "학생부", provider = AuthProvider.GOOGLE, role = Role.ADMIN, adminType = AdminType.STAFF))
            val local = persist(User(email = email, name = "가입자", provider = AuthProvider.LOCAL, password = "encoded", role = Role.STUDENT))
            entityManager.persist(
                RefreshToken(
                    tokenHash = UUID.randomUUID().toString().replace("-", "").repeat(2),
                    user = local,
                    familyId = UUID.randomUUID().toString(),
                    expiresAt = LocalDateTime.now().plusDays(30),
                ),
            )
            staff to requireNotNull(local.id)
        }
        assertEquals(listOf(localId), adminLocalAccountService.search(email).accounts.map { it.userId })

        adminLocalAccountService.deactivate(staff, localId)

        val withdrawn = tx { requireNotNull(entityManager.find(User::class.java, localId)) }
        assertTrue(withdrawn.isWithdrawn)
        assertNotEquals(email, withdrawn.email)
        assertTrue(adminLocalAccountService.search(email).accounts.isEmpty())
        assertNull(userRepository.findByEmail(email))
        val tokens = tx {
            entityManager.createQuery("select count(t) from RefreshToken t where t.user.id = :id", Long::class.javaObjectType)
                .setParameter("id", localId).singleResult
        }
        assertEquals(0L, tokens)

        // 소셜 로그인이 새 계정을 저장하는 것과 같은 insert. 이메일 유일 제약에 걸리지 않아야 한다.
        val social = tx { persist(User(email = email, name = "주인", provider = AuthProvider.GOOGLE, providerId = "g-$runId", role = Role.STUDENT)) }
        assertNotEquals(localId, social.id)
        assertEquals(social.id, userRepository.findByEmail(email)?.id)
    }

    @AfterEach
    fun cleanUp() {
        if (userIds.isEmpty()) return
        tx {
            listOf(
                "delete from RefreshToken t where t.user.id in :ids",
                "delete from User u where u.id in :ids",
            ).forEach { entityManager.createQuery(it).setParameter("ids", userIds).executeUpdate() }
        }
    }
}
