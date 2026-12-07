package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationSetting
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationSettingRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.NotificationException
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.dao.DataIntegrityViolationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationSettingServiceTest {

    private val user = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    // Kotlin non-null 파라미터와 Mockito 매처가 충돌하지 않도록 기본 Answer로 동작을 정한다.
    private val settingsByUserId = mutableMapOf<Long, NotificationSetting>()
    private val saved = mutableListOf<NotificationSetting>()
    private var saveFailure: RuntimeException? = null
    private val repository: NotificationSettingRepository = mock(NotificationSettingRepository::class.java) { invocation ->
        when (invocation.method.name) {
            "findByUserId" -> settingsByUserId[invocation.getArgument(0)]
            "existsByUserIdAndPushEnabledFalse" -> settingsByUserId[invocation.getArgument(0)]?.pushEnabled == false
            "saveAndFlush" -> {
                saveFailure?.let { throw it }
                invocation.getArgument<NotificationSetting>(0).also { saved += it }
            }
            else -> null
        }
    }
    private val service = NotificationSettingService(repository)

    @Test
    fun `설정한 적이 없으면 푸시 수신은 켜짐이다`() {
        assertTrue(service.getSetting(user).pushEnabled)
        assertTrue(service.isPushEnabled(user.id!!))
    }

    @Test
    fun `처음 끄면 설정 행을 새로 저장한다`() {
        val response = service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = false))

        assertFalse(response.pushEnabled)
        assertFalse(saved.single().pushEnabled)
        assertEquals(user, saved.single().user)
    }

    @Test
    fun `이미 설정이 있으면 새로 저장하지 않고 값만 바꾼다`() {
        val existing = NotificationSetting(id = 5L, user = user, pushEnabled = false)
        settingsByUserId[user.id!!] = existing

        val response = service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = true))

        assertTrue(response.pushEnabled)
        assertTrue(existing.pushEnabled)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `끈 사용자는 푸시 대상이 아니다`() {
        settingsByUserId[user.id!!] = NotificationSetting(id = 5L, user = user, pushEnabled = false)

        assertFalse(service.isPushEnabled(user.id!!))
    }

    @Test
    fun `pushEnabled가 없으면 400 예외를 던지고 저장하지 않는다`() {
        assertFailsWith<NotificationException.InvalidSetting> {
            service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = null))
        }
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `첫 저장이 동시에 일어나 유니크 제약에 걸리면 409로 바꾼다`() {
        saveFailure = DataIntegrityViolationException("duplicate user_id")

        assertFailsWith<NotificationException.Conflict> {
            service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = false))
        }
    }
}
