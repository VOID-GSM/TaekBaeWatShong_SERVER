package com.example.taekbaewatshongserver.domain.chat.service

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ResourceLoader
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicReference

/**
 * 채팅방에 들어가는 글의 금칙어 검사.
 *
 * 목록은 `chat.content-filter.words-location`(기본: 앱에 포함된 classpath 파일)에서 읽는다.
 * 배포 서버에서는 `file:` 경로로 바꾸면 코드 수정·재배포 없이 파일만 고쳐 바꿀 수 있고, [reload]가 주기적으로 다시 읽는다.
 */
@Component
class ChatContentFilter(
    private val resourceLoader: ResourceLoader,
    @Value("\${chat.content-filter.words-location}") private val wordsLocation: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 기동 시점에 못 읽으면 필터 없이 채팅이 열리므로 기동을 막는다.
    private val matcher = AtomicReference(load())

    fun containsBannedWord(text: String): Boolean = matcher.get().containsBannedWord(text)

    fun mask(text: String): String = matcher.get().mask(text)

    // 다시 읽다 실패하면(파일을 고치는 도중 등) 직전 목록을 그대로 쓴다.
    @Scheduled(fixedDelayString = "\${chat.content-filter.reload-interval-ms}", initialDelayString = "\${chat.content-filter.reload-interval-ms}")
    fun reload() {
        try {
            val loaded = load()
            val previous = matcher.getAndSet(loaded)
            if (previous.size != loaded.size) {
                log.info("[채팅 금칙어] 목록 다시 읽음 | location: {} | words: {} -> {}", wordsLocation, previous.size, loaded.size)
            }
        } catch (e: Exception) {
            log.warn("[채팅 금칙어] 목록 다시 읽기 실패, 직전 목록 유지 | location: {} | error: {}", wordsLocation, e.message)
        }
    }

    private fun load(): BannedWordMatcher {
        val resource = resourceLoader.getResource(wordsLocation)
        val lines = resource.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLines() }
        return BannedWordMatcher.parse(lines).also {
            check(it.size > 0) { "채팅 금칙어 목록이 비어 있습니다: $wordsLocation" }
        }
    }
}
