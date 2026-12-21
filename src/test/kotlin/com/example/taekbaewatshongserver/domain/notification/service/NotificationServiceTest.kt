package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.entity.Notification
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.NotificationException
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.security.access.AccessDeniedException
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationServiceTest {

    private val notificationRepository: NotificationRepository = mock(NotificationRepository::class.java)
    private val service = NotificationService(notificationRepository, mock(ApplicationEventPublisher::class.java))

    private val student = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val other = User(id = 2L, email = "other@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
    private val parcel = Parcel(id = 3L, deliveryCompany = "CJ대한통운", invoiceNumber = InvoiceNumber.from("604112345678"), alias = "운동화", owner = student)

    // Mockito 매처는 null을 돌려주므로, Kotlin non-null 인자 자리에 쓸 수 있게 감싼다.
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyValue(): T {
        ArgumentMatchers.any<T>()
        return null as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> eqValue(value: T): T {
        ArgumentMatchers.eq(value)
        return value
    }

    private fun notification(id: Long, recipient: User = student) = Notification(
        id = id,
        type = NotificationType.ARRIVED,
        title = "택배가 도착했습니다",
        message = "[운동화] 택배가 도착했습니다.",
        parcel = parcel,
        recipient = recipient,
    )

    @Test
    fun `모두 읽음은 벌크 update 결과 개수와 남은 안 읽은 수를 돌려준다`() {
        `when`(notificationRepository.markAllAsReadOf(student)).thenReturn(12)
        `when`(notificationRepository.countByRecipientAndIsReadFalseAndDeletedAtIsNull(student)).thenReturn(0L)

        val response = service.markAllAsRead(student)

        assertEquals(12, response.updatedCount)
        assertEquals(0, response.unreadCount)
    }

    @Test
    fun `알림 한 건 삭제는 행을 지우지 않고 숨긴다`() {
        val target = notification(10L)
        `when`(notificationRepository.findById(10L)).thenReturn(Optional.of(target))

        service.delete(student, 10L)

        assertTrue(target.isDeleted)
        assertNotNull(target.deletedAt)
        verify(notificationRepository, never()).delete(anyValue())
    }

    @Test
    fun `남의 알림은 삭제할 수 없다`() {
        val target = notification(10L, recipient = other)
        `when`(notificationRepository.findById(10L)).thenReturn(Optional.of(target))

        assertFailsWith<AccessDeniedException> { service.delete(student, 10L) }
        assertNull(target.deletedAt)
    }

    @Test
    fun `없거나 이미 지운 알림은 삭제·읽음 처리가 404다`() {
        val deleted = notification(10L).also { it.delete() }
        `when`(notificationRepository.findById(10L)).thenReturn(Optional.of(deleted))
        `when`(notificationRepository.findById(11L)).thenReturn(Optional.empty())

        assertFailsWith<NotificationException.NotFound> { service.delete(student, 10L) }
        assertFailsWith<NotificationException.NotFound> { service.markAsRead(student, 10L) }
        assertFailsWith<NotificationException.NotFound> { service.delete(student, 11L) }
    }

    @Test
    fun `ID 없이 지우면 받은 알림을 모두 지운다`() {
        `when`(notificationRepository.softDeleteAllOf(anyValue(), anyValue())).thenReturn(30)

        val response = service.deleteAll(student, null)

        assertEquals(30, response.deletedCount)
        verify(notificationRepository).softDeleteAllOf(eqValue(student), anyValue())
    }

    @Test
    fun `ID를 주면 중복을 뺀 그 알림만 지운다`() {
        `when`(notificationRepository.softDeleteAllOfByIds(anyValue(), anyValue(), anyValue())).thenReturn(2)

        val response = service.deleteAll(student, listOf(1L, 2L, 2L))

        assertEquals(2, response.deletedCount)
        verify(notificationRepository).softDeleteAllOfByIds(eqValue(student), eqValue(setOf(1L, 2L)), anyValue())
        verify(notificationRepository, never()).softDeleteAllOf(anyValue(), anyValue())
    }
}
