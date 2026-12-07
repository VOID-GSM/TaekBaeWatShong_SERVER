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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationSettingServiceTest {

    private val user = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    // Kotlin non-null 파라미터와 Mockito 매처가 충돌하지 않도록 기본 Answer로 동작을 정한다.
    private val settingsByUserId = mutableMapOf<Long, NotificationSetting>()
    private val upserts = mutableListOf<Pair<Long, Boolean>>()
    private val repository: NotificationSettingRepository = mock(NotificationSettingRepository::class.java) { invocation ->
        when (invocation.method.name) {
            "findByUserId" -> settingsByUserId[invocation.getArgument(0)]
            "existsByUserIdAndPushEnabledFalse" -> settingsByUserId[invocation.getArgument(0)]?.pushEnabled == false
            "upsert" -> {
                upserts += invocation.getArgument<Long>(0) to invocation.getArgument<Boolean>(1)
                1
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
    fun `변경하면 upsert 한 번으로 저장하고 보낸 값을 돌려준다`() {
        val response = service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = false))

        assertFalse(response.pushEnabled)
        assertEquals(listOf(user.id!! to false), upserts)
    }

    @Test
    fun `이미 설정이 있어도 같은 upsert로 값을 바꾼다`() {
        settingsByUserId[user.id!!] = NotificationSetting(id = 5L, user = user, pushEnabled = false)

        val response = service.updateSetting(user, NotificationSettingUpdateRequest(pushEnabled = true))

        assertTrue(response.pushEnabled)
        assertEquals(listOf(user.id!! to true), upserts)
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
        assertTrue(upserts.isEmpty())
    }
}
