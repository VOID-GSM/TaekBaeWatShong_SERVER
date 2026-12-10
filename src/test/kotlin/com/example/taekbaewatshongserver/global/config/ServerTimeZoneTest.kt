package com.example.taekbaewatshongserver.global.config

import com.example.taekbaewatshongserver.domain.notification.service.UnclaimedReminderScheduler
import org.junit.jupiter.api.Test
import org.springframework.scheduling.annotation.Scheduled
import java.time.ZoneId
import java.util.TimeZone
import kotlin.test.assertEquals

class ServerTimeZoneTest {

    @Test
    fun `서버 기준 시간대는 KST다`() {
        assertEquals(ZoneId.of("Asia/Seoul"), ZoneId.of(ServerTimeZone.ID))
    }

    @Test
    fun `테스트 JVM도 서버와 같은 시간대로 돈다`() {
        assertEquals(ServerTimeZone.ID, TimeZone.getDefault().id)
    }

    @Test
    fun `미수령 리마인더는 서버 OS 시간대가 아니라 KST 기준으로 실행된다`() {
        val scheduled = UnclaimedReminderScheduler::class.java
            .getMethod("sendUnclaimedReminders")
            .getAnnotation(Scheduled::class.java)

        assertEquals(ServerTimeZone.ID, scheduled.zone)
    }
}
