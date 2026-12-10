package com.example.taekbaewatshongserver

import com.example.taekbaewatshongserver.global.config.ServerTimeZone
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import java.time.ZoneId
import java.util.TimeZone

@SpringBootApplication
@EnableAsync
@EnableScheduling
class TaekBaeWatShongServerApplication

fun main(args: Array<String>) {
    // 배포 서버 OS 시간대와 상관없이 LocalDateTime.now()가 KST 시각을 만들도록 스프링이 뜨기 전에 고정한다.
    TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(ServerTimeZone.ID)))
    runApplication<TaekBaeWatShongServerApplication>(*args)
}
