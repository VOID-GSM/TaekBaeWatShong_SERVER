package com.example.taekbaewatshongserver.domain.kiosk.service

import com.example.taekbaewatshongserver.domain.driver.entity.Driver
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSession
import com.example.taekbaewatshongserver.domain.kiosk.entity.KioskSessionType
import com.example.taekbaewatshongserver.domain.kiosk.repository.KioskSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.KioskException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64
import java.util.HexFormat

@Service
@Transactional(readOnly = true)
class KioskSessionService(
    private val kioskSessionRepository: KioskSessionRepository,
) {
    private val secureRandom = SecureRandom()

    @Transactional
    fun openForDriver(kiosk: User, driver: Driver, now: LocalDateTime = LocalDateTime.now()): IssuedKioskSession = open(kiosk, KioskSessionType.DRIVER, driver = driver, claimer = null, now = now)

    @Transactional
    fun openForClaimer(kiosk: User, claimer: User, now: LocalDateTime = LocalDateTime.now()): IssuedKioskSession = open(kiosk, KioskSessionType.CLAIMER, driver = null, claimer = claimer, now = now)

    /**
     * 세션 토큰을 확인하고 유효 시간을 연장한다.
     * 다른 키오스크가 연 세션, 만료된 세션, 종류가 다른 세션은 모두 없는 세션과 같게 401로 응답한다.
     */
    @Transactional
    fun resolve(kiosk: User, rawToken: String?, type: KioskSessionType, now: LocalDateTime = LocalDateTime.now()): KioskSession {
        val token = rawToken?.trim()?.ifEmpty { null } ?: throw KioskException.InvalidSession()
        val session = kioskSessionRepository.findByTokenHash(hash(token))
            ?.takeIf { it.kiosk.id == kiosk.id && it.type == type && !it.isExpired(now) }
            ?: throw KioskException.InvalidSession()
        session.extend(now)
        return session
    }

    /** 없거나 이미 끝난 세션이어도 결과는 같으므로 그대로 성공한다. */
    @Transactional
    fun close(kiosk: User, rawToken: String?) {
        val token = rawToken?.trim()?.ifEmpty { null } ?: return
        kioskSessionRepository.deleteByKioskAndTokenHash(kiosk, hash(token))
    }

    @Transactional
    fun closeAllOf(kiosk: User): Int = kioskSessionRepository.deleteAllOfKiosk(kiosk)

    @Transactional
    fun deleteExpiredSessions(now: LocalDateTime): Int = kioskSessionRepository.deleteAllExpired(now)

    // 키오스크 한 대는 한 번에 한 사람만 응대하므로, 새 세션을 열면 그 키오스크의 이전 세션은 닫는다.
    private fun open(kiosk: User, type: KioskSessionType, driver: Driver?, claimer: User?, now: LocalDateTime): IssuedKioskSession {
        kioskSessionRepository.deleteAllOfKiosk(kiosk)
        val token = generate()
        val session = kioskSessionRepository.save(
            KioskSession(
                tokenHash = hash(token),
                type = type,
                kiosk = kiosk,
                driver = driver,
                claimer = claimer,
                expiresAt = now.plus(KioskSession.VALIDITY),
                createdAt = now,
            ),
        )
        return IssuedKioskSession(token = token, session = session)
    }

    private fun generate(): String {
        val bytes = ByteArray(TOKEN_BYTES).also(secureRandom::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // MessageDigest는 스레드 안전하지 않으므로 호출마다 새로 만든다.
    private fun hash(raw: String): String {
        val digest = MessageDigest.getInstance(HASH_ALGORITHM).digest(raw.toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }

    data class IssuedKioskSession(
        val token: String,
        val session: KioskSession,
    )

    companion object {
        const val HEADER = "X-Kiosk-Session"
        private const val TOKEN_BYTES = 32
        private const val HASH_ALGORITHM = "SHA-256"
    }
}
