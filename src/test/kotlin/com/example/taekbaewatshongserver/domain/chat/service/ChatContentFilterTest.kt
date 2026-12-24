package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoom
import com.example.taekbaewatshongserver.domain.chat.entity.ChatRoomType
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.user.entity.AdminType
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatException
import com.example.taekbaewatshongserver.global.security.AdminBootstrap
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import org.springframework.core.io.DefaultResourceLoader
import java.io.File
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatContentFilterTest {

    @TempDir
    lateinit var dir: Path

    private fun filterOf(file: File) = ChatContentFilter(DefaultResourceLoader(), "file:${file.absolutePath}")

    private fun wordsFile(vararg lines: String): File = dir.resolve("banned-words.txt").toFile().apply {
        writeText(lines.joinToString("\n"), Charsets.UTF_8)
    }

    @Test
    fun `기본 목록은 classpath에서 읽는다`() {
        val filter = ChatContentFilter(DefaultResourceLoader(), "classpath:chat/banned-words.txt")

        assertTrue(filter.containsBannedWord("씨발"))
        assertFalse(filter.containsBannedWord("택배 어디에 두셨나요?"))
    }

    @Test
    fun `외부 파일을 고치면 다시 읽을 때 반영된다`() {
        val file = wordsFile("시발")
        val filter = filterOf(file)
        assertFalse(filter.containsBannedWord("바보"))

        file.writeText("시발\n바보", Charsets.UTF_8)
        filter.reload()

        assertTrue(filter.containsBannedWord("바보"))
    }

    @Test
    fun `다시 읽다 실패하면 직전 목록을 유지한다`() {
        val file = wordsFile("시발")
        val filter = filterOf(file)

        file.writeText("# 주석만 남음", Charsets.UTF_8)
        filter.reload()
        assertTrue(filter.containsBannedWord("시발"))

        file.delete()
        filter.reload()
        assertTrue(filter.containsBannedWord("시발"))
    }

    @Test
    fun `기동할 때 목록을 못 읽거나 비어 있으면 실패한다`() {
        assertFailsWith<Exception> { ChatContentFilter(DefaultResourceLoader(), "file:${dir.resolve("missing.txt")}") }
        assertFailsWith<IllegalStateException> { filterOf(wordsFile("# 비어 있음", "!허용어만")) }
    }

    @Test
    fun `금칙어가 있는 메시지는 저장·발행하지 않고 400으로 거부한다`() {
        val staff = User(id = 1L, email = "t@gsm.hs.kr", name = "김선생", provider = AuthProvider.LOCAL, role = Role.ADMIN, adminType = AdminType.STAFF)
        val student = User(id = 2L, email = "s@gsm.hs.kr", name = "김학생", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        val room = ChatRoom(id = 10L, type = ChatRoomType.STAFF, participantLow = staff, participantHigh = student)

        val chatRoomRepository = mock(ChatRoomRepository::class.java)
        val chatMessageRepository = mock(ChatMessageRepository::class.java)
        val chatSocketPublisher = mock(ChatSocketPublisher::class.java)
        val eventPublisher = mock(ApplicationEventPublisher::class.java)
        `when`(chatRoomRepository.findWithParticipantsById(10L)).thenReturn(room)
        val service = ChatService(
            chatRoomRepository = chatRoomRepository,
            chatMessageRepository = chatMessageRepository,
            userRepository = mock(UserRepository::class.java),
            chatRoomCreator = mock(ChatRoomCreator::class.java),
            chatUnreadCounter = mock(ChatUnreadCounter::class.java),
            chatSocketPublisher = chatSocketPublisher,
            chatBlockService = mock(ChatBlockService::class.java),
            chatContentFilter = filterOf(wordsFile("시발")),
            adminBootstrap = AdminBootstrap("admin@gsm.hs.kr"),
            eventPublisher = eventPublisher,
        )

        val e = assertFailsWith<ChatException.InappropriateContent> {
            service.sendMessage(student, 10L, ChatMessageSendRequest(content = "  아 시 1 발  "))
        }

        assertEquals("부적절한 표현이 포함되어 있어 메시지를 보낼 수 없습니다. 내용을 수정해주세요.", e.message)
        verifyNoInteractions(chatMessageRepository, chatSocketPublisher, eventPublisher)
    }
}
