package com.example.taekbaewatshongserver.domain.notification.service

import com.example.taekbaewatshongserver.domain.notification.entity.Notification
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.notification.repository.NotificationRepository
import com.example.taekbaewatshongserver.domain.parcel.entity.InvoiceNumber
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnclaimedReminderSchedulerTest {

    private val parcelRepository: ParcelRepository = mock(ParcelRepository::class.java)
    private val notificationRepository: NotificationRepository = mock(NotificationRepository::class.java)
    private val notificationService = NotificationService(notificationRepository, mock(ApplicationEventPublisher::class.java))
    private val scheduler = UnclaimedReminderScheduler(parcelRepository, notificationRepository, notificationService, "1,3,5")

    // 저장된 알림. 이미 보낸 단계인지 확인하는 조회가 이 목록을 본다.
    private val saved = mutableListOf<Notification>()

    private val owner = User(id = 1L, email = "student@gsm.hs.kr", name = "이학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)

    // 23:50에 도착한 택배
    private val arrivedAt = LocalDateTime.of(2026, 11, 29, 23, 50)
    private val parcel = Parcel(
        id = 3L,
        deliveryCompany = "CJ대한통운",
        invoiceNumber = InvoiceNumber.from("604112345678"),
        alias = "운동화",
        owner = owner,
        status = ParcelStatus.ARRIVED,
        arrivedAt = arrivedAt,
    )

    // Mockito 매처는 null을 돌려주므로, Kotlin non-null 인자 자리에 쓸 수 있게 감싼다.
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyValue(): T {
        ArgumentMatchers.any<T>()
        return null as T
    }

    @BeforeEach
    fun setUp() {
        `when`(parcelRepository.findAllByStatusOrderByCreatedAtDesc(ParcelStatus.ARRIVED)).thenReturn(listOf(parcel))
        `when`(notificationRepository.save(anyValue<Notification>())).thenAnswer { invocation ->
            invocation.getArgument<Notification>(0).also { saved.add(it) }
        }
        `when`(notificationRepository.existsByParcelAndTypeAndUnclaimedDays(anyValue(), anyValue(), anyInt())).thenAnswer { invocation ->
            val parcel = invocation.getArgument<Parcel>(0)
            val type = invocation.getArgument<NotificationType>(1)
            val days = invocation.getArgument<Int>(2)
            saved.any { it.parcel.id == parcel.id && it.type == type && it.unclaimedDays == days }
        }
    }

    private fun at(date: LocalDate, time: LocalTime = LocalTime.of(8, 0)) = LocalDateTime.of(date, time)

    @Test
    fun `23시 50분에 도착한 택배는 다음 날 8시에는 재알림을 보내지 않는다`() {
        scheduler.sendUnclaimedReminders(at(LocalDate.of(2026, 11, 30)))

        assertTrue(saved.isEmpty())
    }

    @Test
    fun `23시 50분에 도착한 택배는 24시간이 지난 뒤 첫 실행에서 1일째 재알림을 보낸다`() {
        scheduler.sendUnclaimedReminders(at(LocalDate.of(2026, 12, 1)))

        assertEquals(1, saved.size)
        assertEquals(1, saved.single().unclaimedDays)
        assertEquals("[운동화] 택배가 도착 후 1일째 보관 중입니다. 수령해주세요.", saved.single().message)
    }

    @Test
    fun `24시간이 되는 순간에 실행되면 그때 1일째 재알림을 보낸다`() {
        scheduler.sendUnclaimedReminders(arrivedAt.plusHours(24).minusNanos(1))
        assertTrue(saved.isEmpty())

        scheduler.sendUnclaimedReminders(arrivedAt.plusHours(24))
        assertEquals(listOf(1), saved.map { it.unclaimedDays })
    }

    @Test
    fun `매일 실행해도 단계마다 정확히 한 번씩만 보낸다`() {
        val sentOn = mutableMapOf<Int, LocalDate>()
        var date = LocalDate.of(2026, 11, 30)
        repeat(8) {
            val before = saved.size
            scheduler.sendUnclaimedReminders(at(date))
            // 같은 날 다시 돌아도(재시작 등) 더 보내지 않는다.
            scheduler.sendUnclaimedReminders(at(date, LocalTime.of(8, 30)))
            saved.drop(before).forEach { sentOn[it.unclaimedDays!!] = date }
            date = date.plusDays(1)
        }

        assertEquals(listOf(1, 3, 5), saved.map { it.unclaimedDays })
        // 도착 후 24·72·120시간이 지난 뒤의 첫 8시 실행
        assertEquals(
            mapOf(1 to LocalDate.of(2026, 12, 1), 3 to LocalDate.of(2026, 12, 3), 5 to LocalDate.of(2026, 12, 5)),
            sentOn,
        )
    }

    @Test
    fun `08시부터 20시까지 매시 실행하면 낮에 단계에 이른 택배는 1시간 안에 단계마다 한 번씩 보낸다`() {
        // 월요일 14:00에 도착한 택배
        val daytimeParcel = Parcel(
            id = 4L,
            deliveryCompany = "CJ대한통운",
            invoiceNumber = InvoiceNumber.from("604112345679"),
            alias = "책",
            owner = owner,
            status = ParcelStatus.ARRIVED,
            arrivedAt = LocalDateTime.of(2026, 11, 30, 14, 0),
        )
        `when`(parcelRepository.findAllByStatusOrderByCreatedAtDesc(ParcelStatus.ARRIVED)).thenReturn(listOf(daytimeParcel))

        val sentAt = mutableMapOf<Int, LocalDateTime>()
        var date = LocalDate.of(2026, 11, 30)
        repeat(7) {
            for (hour in 8..20) {
                val runAt = at(date, LocalTime.of(hour, 0))
                val before = saved.size
                scheduler.sendUnclaimedReminders(runAt)
                saved.drop(before).forEach { sentAt[it.unclaimedDays!!] = runAt }
            }
            date = date.plusDays(1)
        }

        assertEquals(listOf(1, 3, 5), saved.map { it.unclaimedDays })
        assertEquals(
            mapOf(
                1 to LocalDateTime.of(2026, 12, 1, 14, 0),
                3 to LocalDateTime.of(2026, 12, 3, 14, 0),
                5 to LocalDateTime.of(2026, 12, 5, 14, 0),
            ),
            sentAt,
        )
    }

    @Test
    fun `08시부터 20시까지 매시 실행하면 20시 이후에 단계에 이른 택배는 다음 날 08시에 보낸다`() {
        val sentAt = mutableListOf<LocalDateTime>()
        var date = LocalDate.of(2026, 11, 30)
        repeat(3) {
            for (hour in 8..20) {
                val runAt = at(date, LocalTime.of(hour, 0))
                val before = saved.size
                scheduler.sendUnclaimedReminders(runAt)
                repeat(saved.size - before) { sentAt.add(runAt) }
            }
            date = date.plusDays(1)
        }

        // 23:50 도착 → 다음 날 23:50에 1일째 → 그다음 08:00 실행에서 한 번
        assertEquals(listOf(1), saved.map { it.unclaimedDays })
        assertEquals(listOf(LocalDateTime.of(2026, 12, 1, 8, 0)), sentAt)
    }

    @Test
    fun `실행을 건너뛰어도 도달한 가장 높은 단계 중 보내지 않은 것을 한 번 보낸다`() {
        // 1일째 알림 뒤 서버가 내려가 3일째 실행을 놓쳤다.
        scheduler.sendUnclaimedReminders(at(LocalDate.of(2026, 12, 1)))
        scheduler.sendUnclaimedReminders(at(LocalDate.of(2026, 12, 4)))
        scheduler.sendUnclaimedReminders(at(LocalDate.of(2026, 12, 4), LocalTime.of(9, 0)))

        assertEquals(listOf(1, 3), saved.map { it.unclaimedDays })
        assertEquals("[운동화] 택배가 도착 후 4일째 보관 중입니다. 수령해주세요.", saved.last().message)
    }
}
