package com.example.taekbaewatshongserver.domain.auth.service

import com.example.taekbaewatshongserver.global.security.oauth.AppleRevokeClient
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`

class AppleTokenRevokerTest {

    private val service = mock(AppleTokenService::class.java)
    private val client = mock(AppleRevokeClient::class.java)
    private val revoker = AppleTokenRevoker(service, client, maxAttempts = 3)

    @Test
    fun `폐기에 성공하면 토큰 행을 지운다`() {
        `when`(service.pendingRefreshToken(5L)).thenReturn("token")
        `when`(client.revokeRefreshToken("token")).thenReturn(AppleRevokeClient.Result.REVOKED)

        revoker.onRevokeRequested(AppleTokenRevokeRequestedEvent(5L))

        verify(service).markRevoked(5L)
        verify(service, never()).recordRevokeFailure(5L)
    }

    @Test
    fun `Apple이 이미 쓸 수 없는 토큰이라고 하면 다시 시도하지 않고 지운다`() {
        `when`(service.pendingRefreshToken(5L)).thenReturn("token")
        `when`(client.revokeRefreshToken("token")).thenReturn(AppleRevokeClient.Result.ALREADY_INVALID)

        revoker.revoke(5L)

        verify(service).markRevoked(5L)
    }

    @Test
    fun `폐기에 실패하면 행을 남기고 실패 횟수만 올린다`() {
        `when`(service.pendingRefreshToken(5L)).thenReturn("token")
        `when`(client.revokeRefreshToken("token")).thenReturn(AppleRevokeClient.Result.FAILED)
        `when`(service.recordRevokeFailure(5L)).thenReturn(3)

        revoker.revoke(5L)

        verify(service).recordRevokeFailure(5L)
        verify(service, never()).markRevoked(5L)
    }

    @Test
    fun `저장된 토큰을 복호화하지 못하면 Apple을 부르지 않고 실패로 기록한다`() {
        `when`(service.pendingRefreshToken(5L)).thenThrow(IllegalStateException("bad key"))

        revoker.revoke(5L)

        verifyNoInteractions(client)
        verify(service).recordRevokeFailure(5L)
    }

    @Test
    fun `이미 폐기돼 대기 중인 토큰이 없으면 아무것도 하지 않는다`() {
        `when`(service.pendingRefreshToken(5L)).thenReturn(null)

        revoker.revoke(5L)

        verifyNoInteractions(client)
        verify(service, never()).markRevoked(5L)
    }

    @Test
    fun `재시도는 최대 횟수 미만으로 실패한 대기 토큰을 모두 다시 시도한다`() {
        `when`(service.findPendingRevokeIds(3)).thenReturn(listOf(5L, 6L))
        `when`(service.pendingRefreshToken(5L)).thenReturn("token-5")
        `when`(service.pendingRefreshToken(6L)).thenReturn("token-6")
        `when`(client.revokeRefreshToken("token-5")).thenReturn(AppleRevokeClient.Result.FAILED)
        `when`(client.revokeRefreshToken("token-6")).thenReturn(AppleRevokeClient.Result.REVOKED)
        `when`(service.recordRevokeFailure(5L)).thenReturn(2)

        revoker.retryPending()

        verify(service).recordRevokeFailure(5L)
        verify(service).markRevoked(6L)
    }

    @Test
    fun `재시도 중 한 건에서 DB 예외가 나도 나머지 토큰은 계속 시도한다`() {
        `when`(service.findPendingRevokeIds(3)).thenReturn(listOf(5L, 6L))
        `when`(service.pendingRefreshToken(5L)).thenReturn("token-5")
        `when`(service.pendingRefreshToken(6L)).thenReturn("token-6")
        `when`(client.revokeRefreshToken("token-5")).thenReturn(AppleRevokeClient.Result.REVOKED)
        `when`(client.revokeRefreshToken("token-6")).thenReturn(AppleRevokeClient.Result.REVOKED)
        `when`(service.markRevoked(5L)).thenThrow(IllegalStateException("db down"))

        revoker.retryPending()

        verify(service).markRevoked(6L)
    }
}
