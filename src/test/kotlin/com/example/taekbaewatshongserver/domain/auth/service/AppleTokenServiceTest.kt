package com.example.taekbaewatshongserver.domain.auth.service

import com.example.taekbaewatshongserver.domain.auth.entity.AppleToken
import com.example.taekbaewatshongserver.domain.auth.repository.AppleTokenRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.security.oauth.AppleOAuth2Properties
import com.example.taekbaewatshongserver.global.security.oauth.AppleTokenCipher
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.context.ApplicationEventPublisher
import java.util.Base64
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleTokenServiceTest {

    private val admin = User(id = 1L, email = "admin@icloud.com", name = "관리자", provider = AuthProvider.APPLE, role = Role.ADMIN)
    private val googleAdmin = User(id = 2L, email = "admin@gmail.com", name = "관리자", provider = AuthProvider.GOOGLE, role = Role.ADMIN)

    private val repository = mock(AppleTokenRepository::class.java)
    private val eventPublisher = mock(ApplicationEventPublisher::class.java)
    private val cipher = AppleTokenCipher(AppleOAuth2Properties(tokenEncryptionKey = Base64.getEncoder().encodeToString(ByteArray(32))))
    private val service = AppleTokenService(repository, cipher, eventPublisher)

    private fun stored(user: User = admin, plain: String = "old-token", revokeRequested: Boolean = false) = AppleToken(
        id = 5L,
        user = user,
        encryptedRefreshToken = cipher.encrypt(plain),
    ).also {
        if (revokeRequested) it.requestRevoke(java.time.LocalDateTime.now())
        `when`(repository.findByUser(user)).thenReturn(it)
        `when`(repository.findById(5L)).thenReturn(Optional.of(it))
    }

    @Test
    fun `처음 저장하면 암호화한 토큰으로 새 행을 만든다`() {
        service.save(admin, "new-token")

        val captor = ArgumentCaptor.forClass(AppleToken::class.java)
        verify(repository).save(captor.capture())
        assertEquals(admin, captor.value.user)
        assertEquals("new-token", cipher.decrypt(captor.value.encryptedRefreshToken))
    }

    @Test
    fun `다시 로그인하면 기존 행의 토큰을 새 토큰으로 바꾼다`() {
        val token = stored()

        service.save(admin, "new-token")

        assertEquals("new-token", cipher.decrypt(token.encryptedRefreshToken))
        verify(repository, never()).save(token)
    }

    @Test
    fun `탈퇴하면 토큰을 폐기 대기로 표시하고 커밋 뒤 폐기할 이벤트를 낸다`() {
        val token = stored()

        service.requestRevoke(admin)

        assertNotNull(token.revokeRequestedAt)
        verify(eventPublisher).publishEvent(AppleTokenRevokeRequestedEvent(tokenId = 5L))
    }

    @Test
    fun `같은 이메일의 Google 관리자가 Apple로 로그인해 둔 토큰도 폐기한다`() {
        stored(user = googleAdmin)

        service.requestRevoke(googleAdmin)

        verify(eventPublisher).publishEvent(AppleTokenRevokeRequestedEvent(tokenId = 5L))
    }

    @Test
    fun `저장된 토큰이 없으면(Apple이 아닌 계정, 토큰 저장 전에 로그인한 Apple 계정) 아무것도 하지 않는다`() {
        service.requestRevoke(googleAdmin)
        service.requestRevoke(admin)

        verifyNoInteractions(eventPublisher)
    }

    @Test
    fun `폐기 대기 중인 토큰만 평문으로 돌려준다`() {
        stored(revokeRequested = false)
        assertNull(service.pendingRefreshToken(5L))

        stored(revokeRequested = true)
        assertEquals("old-token", service.pendingRefreshToken(5L))

        `when`(repository.findById(6L)).thenReturn(Optional.empty())
        assertNull(service.pendingRefreshToken(6L))
    }

    @Test
    fun `실패를 기록하면 시도 횟수를 올려 돌려준다`() {
        val token = stored(revokeRequested = true)

        assertEquals(1, service.recordRevokeFailure(5L))
        assertEquals(2, service.recordRevokeFailure(5L))
        assertTrue(token.isRevokeRequested)
    }
}
