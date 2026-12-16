package com.example.taekbaewatshongserver.domain.chat.service

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageReportRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatReportProcessRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatMessageReportResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatReportListResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatReportResponse
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessage
import com.example.taekbaewatshongserver.domain.chat.entity.ChatMessageReport
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageReportRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatMessageRepository
import com.example.taekbaewatshongserver.domain.chat.repository.ChatRoomRepository
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.exception.ChatException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * 채팅 메시지 신고와 관리자 처리.
 *
 * 채팅방 참여자가 상대가 보낸 메시지를 신고하고, 관리자(ADMIN)가 처리 완료·기각으로 상태를 바꾼다.
 * 처리 완료와 함께 메시지를 숨기면 참여자에게는 내용 대신 안내 문구가 보이고, 관리자는 계속 원래 내용을 본다.
 */
@Service
@Transactional(readOnly = true)
class ChatReportService(
    private val chatMessageReportRepository: ChatMessageReportRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val chatRoomRepository: ChatRoomRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun report(user: User, messageId: Long, request: ChatMessageReportRequest): ChatMessageReportResponse {
        val message = chatMessageRepository.findWithRoomById(messageId)
            ?: throw ChatException.MessageNotFound()
        if (!message.room.contains(user)) {
            throw ChatException.NotParticipant()
        }
        if (message.sender.id == user.id) {
            throw ChatException.OwnMessageReport()
        }
        if (chatMessageReportRepository.existsByMessageAndReporter(message, user)) {
            throw ChatException.AlreadyReported()
        }

        val report = try {
            chatMessageReportRepository.saveAndFlush(
                ChatMessageReport(
                    message = message,
                    reporter = user,
                    reason = request.reason,
                    detail = request.detail?.trim()?.ifEmpty { null },
                ),
            )
        } catch (e: DataIntegrityViolationException) {
            // 같은 신고가 동시에 들어와 유니크 제약에 걸린 경우다. 이 요청은 어차피 롤백되므로 중복 신고로 응답한다.
            throw ChatException.AlreadyReported()
        }

        log.info("[채팅 신고] reportId: {} | messageId: {} | reason: {}", report.id, messageId, report.reason)
        return ChatMessageReportResponse.from(report)
    }

    fun getReports(status: ChatReportStatus?): ChatReportListResponse {
        val reports = if (status != null) {
            chatMessageReportRepository.findAllByStatusOrderByIdDesc(status)
        } else {
            chatMessageReportRepository.findAllByOrderByIdDesc()
        }
        return ChatReportListResponse(reports.map { ChatReportResponse.from(it) })
    }

    fun getReport(reportId: Long): ChatReportResponse = ChatReportResponse.from(findReport(reportId))

    @Transactional
    fun process(admin: User, reportId: Long, request: ChatReportProcessRequest): ChatReportResponse {
        if (request.hideMessage && request.status != ChatReportStatus.RESOLVED) {
            throw ChatException.InvalidReportProcess()
        }
        val report = findReport(reportId)
        val now = LocalDateTime.now()

        report.process(request.status, admin, now)
        if (request.hideMessage) {
            hide(report.message, now)
        }

        log.info(
            "[채팅 신고 처리] reportId: {} | status: {} | hideMessage: {} | adminId: {}",
            report.id,
            report.status,
            request.hideMessage,
            admin.id,
        )
        // 숨김은 조건부 UPDATE로 반영하고 영속성 컨텍스트를 비우므로, 응답은 다시 읽은 최신 상태로 만든다.
        return ChatReportResponse.from(if (request.hideMessage) findReport(reportId) else report)
    }

    /**
     * 동시에 들어온 읽음 처리나 새 메시지를 덮어쓰지 않도록 더티 체킹 대신 바꿀 컬럼만 조건부로 UPDATE한다.
     * 채팅방 목록의 미리보기에 숨긴 내용이 남지 않도록, 이 메시지가 아직 방의 마지막 메시지면 미리보기도 바꾼다.
     */
    private fun hide(message: ChatMessage, now: LocalDateTime) {
        val roomId = message.room.id
        val createdAt = message.createdAt
        chatMessageRepository.hideById(message.id, now)
        chatRoomRepository.replacePreviewIfLast(roomId, ChatMessage.HIDDEN_CONTENT, createdAt)
    }

    private fun findReport(reportId: Long): ChatMessageReport = chatMessageReportRepository.findWithDetailsById(reportId)
        ?: throw ChatException.ReportNotFound()
}
