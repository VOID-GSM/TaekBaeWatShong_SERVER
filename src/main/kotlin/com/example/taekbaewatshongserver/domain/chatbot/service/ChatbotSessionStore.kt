package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotActiveSessionResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotMessageListResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotReplyResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotSessionResponse
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotFallbackReason
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.repository.UserRepository
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 챗봇 상담의 DB 작업만 모은다. [ChatbotService]가 LLM 호출을 트랜잭션 밖에서 하도록,
 * 한 질문을 "준비(질문 저장) → (트랜잭션 밖 LLM) → 답변 저장" 두 개의 짧은 트랜잭션으로 나눈다.
 */
@Component
@Transactional(readOnly = true)
class ChatbotSessionStore(
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val chatbotMessageRepository: ChatbotMessageRepository,
    private val userRepository: UserRepository,
    private val properties: ChatbotProperties,
) {

    /**
     * 학생당 ACTIVE 상담은 하나만 둔다. 기존 ACTIVE 상담은 닫는다.
     *
     * 연계 중인 상담은 잠금이 풀릴 때까지 기다렸다가, 잠근 뒤의 최신 상태로 다시 판단하므로 HANDED_OFF를 덮어쓰지 않는다.
     *
     * 동시에 두 번 시작하면 둘 다 "ACTIVE 없음"을 보고 각자 만들 수 있으므로, 만들기 직전에 users 행을 잠가 직렬화하고
     * 최신 커밋 상태로 다시 조회해 그사이 다른 요청이 만든 ACTIVE 상담이 있으면 그것을 돌려준다.
     * 잠금 순서는 회원 탈퇴와 같은 챗봇 상담 → users다. users를 먼저 잠그면 상담을 잠근 채 별도 트랜잭션으로
     * 채팅방을 만드는 연계와 서로 기다리는데, 두 커넥션에 걸쳐 있어 MySQL이 교착으로 감지하지 못한다.
     * 재조회가 스냅샷이 아닌 최신 커밋을 읽도록 READ_COMMITTED로 연다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun createSession(user: User, now: LocalDateTime = LocalDateTime.now()): ChatbotSessionResponse {
        val activeIds = chatbotSessionRepository.findIdsByUserAndStatus(user, ChatbotSessionStatus.ACTIVE)
        if (activeIds.isNotEmpty()) {
            chatbotSessionRepository.findAllByIdInForUpdate(activeIds)
                .filter { it.isActive }
                .forEach { it.close(now) }
        }

        val locked = userRepository.findByIdForUpdate(requireNotNull(user.id))
        if (locked == null || locked.isWithdrawn) {
            throw AccessDeniedException("탈퇴한 계정은 챗봇 상담을 시작할 수 없습니다.")
        }
        chatbotSessionRepository.findFirstByUserAndStatusOrderByIdDesc(locked, ChatbotSessionStatus.ACTIVE)
            ?.let { return ChatbotSessionResponse.from(it) }

        val session = chatbotSessionRepository.save(ChatbotSession(user = locked, createdAt = now))
        return ChatbotSessionResponse.from(session)
    }

    fun getActive(user: User): ChatbotActiveSessionResponse = ChatbotActiveSessionResponse.from(
        chatbotSessionRepository.findFirstByUserAndStatusOrderByIdDesc(user, ChatbotSessionStatus.ACTIVE),
    )

    fun getMessages(user: User, sessionId: Long): ChatbotMessageListResponse {
        val session = loadOwnedSession(user, sessionId)
        return ChatbotMessageListResponse.of(session, chatbotMessageRepository.findAllBySessionOrderByIdAsc(session))
    }

    /**
     * 세션을 검증하고 학생 질문을 저장한다. 오늘 한도를 다 썼으면 대체 답변까지 저장해 [TurnPreparation.Completed]로 끝낸다.
     * 그렇지 않으면 LLM에 보낼 최근 히스토리(대체 답변 제외, 방금 저장한 질문 포함)를 돌려준다.
     */
    @Transactional
    fun prepareTurn(user: User, sessionId: Long, content: String, now: LocalDateTime = LocalDateTime.now()): TurnPreparation {
        val session = loadOwnedSession(user, sessionId)
        if (!session.isActive) {
            throw ChatbotException.SessionNotActive()
        }

        val question = chatbotMessageRepository.save(ChatbotMessage.question(session, content))

        val usedToday = chatbotMessageRepository.countLlmRepliesSince(user, now.toLocalDate().atStartOfDay())
        if (usedToday >= properties.dailyLimitPerUser) {
            val reply = chatbotMessageRepository.save(
                ChatbotMessage.reply(
                    session = session,
                    content = dailyLimitMessage(properties.dailyLimitPerUser),
                    llmCalled = false,
                    fallbackReason = ChatbotFallbackReason.DAILY_LIMIT,
                    handoffSuggested = true,
                ),
            )
            return TurnPreparation.Completed(ChatbotReplyResponse.of(session, question, reply))
        }

        val history = chatbotMessageRepository.findTop20BySessionAndFallbackReasonIsNullOrderByIdDesc(session)
            .take(properties.historyWindow)
            .reversed()
            .map { HistoryMessage(role = it.role, content = it.content) }

        return TurnPreparation.Ready(sessionId = session.id, questionId = question.id, history = history)
    }

    /**
     * 답변을 저장한다. 준비 이후 다른 요청으로 세션이 연결(HANDED_OFF)됐더라도 답변은 그대로 저장한다.
     */
    @Transactional
    fun saveReply(ready: TurnPreparation.Ready, outcome: ReplyOutcome): ChatbotReplyResponse {
        val session = chatbotSessionRepository.findById(ready.sessionId)
            .orElseThrow { ChatbotException.SessionNotFound() }
        val question = chatbotMessageRepository.findById(ready.questionId)
            .orElseThrow { ChatbotException.SessionNotFound() }

        val reply = chatbotMessageRepository.save(
            ChatbotMessage.reply(
                session = session,
                content = outcome.content,
                llmCalled = outcome.llmCalled,
                fallbackReason = outcome.fallbackReason,
                handoffSuggested = outcome.handoffSuggested,
                handoffTarget = outcome.handoffTarget,
                handoffSummary = outcome.handoffSummary,
            ),
        )
        return ChatbotReplyResponse.of(session, question, reply)
    }

    private fun loadOwnedSession(user: User, sessionId: Long): ChatbotSession {
        val session = chatbotSessionRepository.findWithUserById(sessionId)
            ?: throw ChatbotException.SessionNotFound()
        if (!session.isOwnedBy(user)) {
            throw AccessDeniedException("본인의 챗봇 상담만 이용할 수 있습니다.")
        }
        return session
    }

    sealed interface TurnPreparation {
        data class Completed(val response: ChatbotReplyResponse) : TurnPreparation
        data class Ready(val sessionId: Long, val questionId: Long, val history: List<HistoryMessage>) : TurnPreparation
    }

    data class HistoryMessage(val role: ChatbotMessageRole, val content: String)

    data class ReplyOutcome(
        val content: String,
        val llmCalled: Boolean,
        val fallbackReason: ChatbotFallbackReason? = null,
        val handoffSuggested: Boolean = false,
        val handoffTarget: ChatbotHandoffTarget? = null,
        val handoffSummary: String? = null,
    )

    companion object {
        const val FALLBACK_MESSAGE = "지금은 답변이 어려워요. 담당자에게 연결할까요?"

        fun dailyLimitMessage(limit: Int): String = "오늘 챗봇 질문 한도(${limit}회)를 모두 사용했어요. 담당자에게 연결할까요?"
    }
}
