package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageSendRequest
import com.example.taekbaewatshongserver.domain.chat.service.ChatContentFilter
import com.example.taekbaewatshongserver.domain.chat.service.ChatService
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotAssigneeListResponse
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.ChatbotHandoffResponse
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessageRole
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSession
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotSessionStatus
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotMessageRepository
import com.example.taekbaewatshongserver.domain.chatbot.repository.ChatbotSessionRepository
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatbotException
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 챗봇 상담을 사람 담당자와의 1:1 채팅으로 연결한다.
 *
 * 기존 채팅 경로(방 생성, 메시지 저장, 소켓 발행)를 그대로 쓰고, 첫 메시지로 상담 요약을 학생 명의로 보낸다. 요약의 금칙어는 `*`로 가린다.
 * 전송이 실패하면 전체가 롤백되지만 ChatRoomCreator가 별도 트랜잭션으로 만든 빈 방은 남는다. 다음 시도에서 그 방을 재사용하므로 무해하다.
 */
@Service
@Transactional(readOnly = true)
class ChatbotHandoffService(
    private val chatbotSessionRepository: ChatbotSessionRepository,
    private val chatbotMessageRepository: ChatbotMessageRepository,
    private val chatbotAssigneeSelector: ChatbotAssigneeSelector,
    private val chatService: ChatService,
    private val chatContentFilter: ChatContentFilter,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun getAssignees(user: User, target: ChatbotHandoffTarget): ChatbotAssigneeListResponse {
        requireCouncilAllowed(user, target)
        return ChatbotAssigneeListResponse.from(chatbotAssigneeSelector.availableAssignees(user, target))
    }

    // ChatService.createOrGetHandoffRoom이 이 트랜잭션에 합류하므로, 동시 생성 경합 후 재조회를 위해 같은 격리 수준을 쓴다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    fun handoff(user: User, sessionId: Long, request: ChatbotHandoffRequest): ChatbotHandoffResponse {
        // 같은 세션에 연계가 동시에 와도 두 번째 요청은 잠금에서 기다렸다가 HANDED_OFF를 보고 기존 결과를 돌려준다.
        val session = chatbotSessionRepository.findByIdForUpdate(sessionId)
            ?: throw ChatbotException.SessionNotFound()
        if (!session.isOwnedBy(user)) {
            throw AccessDeniedException("본인의 챗봇 상담만 이용할 수 있습니다.")
        }

        when (session.status) {
            ChatbotSessionStatus.HANDED_OFF -> return alreadyHandedOff(user, session, request)
            ChatbotSessionStatus.CLOSED -> throw ChatbotException.SessionNotActive()
            ChatbotSessionStatus.ACTIVE -> Unit
        }

        requireCouncilAllowed(user, request.target)

        val now = LocalDateTime.now()
        val assignee = request.assigneeId?.let { chatbotAssigneeSelector.choose(user, request.target, it) }
            ?: chatbotAssigneeSelector.select(user, request.target, now)
        val result = chatService.createOrGetHandoffRoom(user, assignee, ChatbotAssigneeSelector.roomTypeOf(request.target))

        // 요약에는 학생이 챗봇에게 한 질문이 그대로 들어갈 수 있다. 금칙어로 연계 자체가 막히면 학생이 담당자에게 닿지 못하므로 가려서 보낸다.
        val summary = chatContentFilter.mask(summaryOf(session, request.summary))
        chatService.sendMessage(user, result.room.id, ChatMessageSendRequest(content = "$SUMMARY_PREFIX$summary"))

        session.handOff(request.target, assignee, result.room.id, now)
        log.info(
            "[챗봇 연계] sessionId: {} | target: {} | assigneeId: {} | roomId: {} | roomCreated: {}",
            session.id,
            request.target,
            assignee.id,
            result.room.id,
            result.created,
        )

        return ChatbotHandoffResponse.of(session, result.room, alreadyHandedOff = false)
    }

    private fun requireCouncilAllowed(user: User, target: ChatbotHandoffTarget) {
        if (target == ChatbotHandoffTarget.STUDENT_COUNCIL && user.provider != AuthProvider.DATAGSM) {
            throw ChatbotException.CouncilHandoffNotAllowed()
        }
    }

    private fun alreadyHandedOff(user: User, session: ChatbotSession, request: ChatbotHandoffRequest): ChatbotHandoffResponse {
        val handedOffTarget = requireNotNull(session.handoffTarget)
        if (handedOffTarget != request.target) {
            throw ChatbotException.AlreadyHandedOff("이미 ${handedOffTarget.description} 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요.")
        }
        // 담당자를 생략했거나 같은 담당자를 고른 재시도만 기존 방을 돌려준다.
        if (request.assigneeId != null && request.assigneeId != session.assignee?.id) {
            throw ChatbotException.AlreadyHandedOff()
        }
        val room = chatService.getRoom(user, requireNotNull(session.chatRoomId))
        return ChatbotHandoffResponse.of(session, room, alreadyHandedOff = true)
    }

    /**
     * 요약 우선순위: 요청 본문 → 이 세션에서 챗봇이 마지막으로 쓴 요약 → 최근 질문 3개 → 고정 문구. 900자로 자른다.
     */
    private fun summaryOf(session: ChatbotSession, requested: String?): String {
        val summary = requested?.trim()?.takeIf { it.isNotEmpty() }
            ?: chatbotMessageRepository
                .findFirstBySessionAndRoleAndHandoffSummaryIsNotNullOrderByIdDesc(session, ChatbotMessageRole.ASSISTANT)
                ?.handoffSummary
            ?: chatbotMessageRepository.findTop3BySessionAndRoleOrderByIdDesc(session, ChatbotMessageRole.USER)
                .takeIf { it.isNotEmpty() }
                ?.reversed()
                ?.joinToString("\n") { "- ${it.content}" }
            ?: NO_CONVERSATION_SUMMARY
        return summary.take(ChatbotMessage.MAX_SUMMARY_LENGTH)
    }

    companion object {
        const val SUMMARY_PREFIX = "[챗봇 상담 요약]\n"
        const val NO_CONVERSATION_SUMMARY = "챗봇 상담 없이 담당자 연결을 요청했습니다."
    }
}
