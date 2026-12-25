package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class ChatException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class RoomNotFound(
        message: String = "해당 채팅방을 찾을 수 없습니다.",
    ) : ChatException(HttpStatus.NOT_FOUND, message)

    class PartnerNotFound(
        message: String = "채팅 상대를 찾을 수 없습니다.",
    ) : ChatException(HttpStatus.NOT_FOUND, message)

    class NotParticipant(
        message: String = "본인이 참여한 채팅방만 이용할 수 있습니다.",
    ) : ChatException(HttpStatus.FORBIDDEN, message)

    class SelfChat(
        message: String = "자신과는 1:1 채팅을 할 수 없습니다.",
    ) : ChatException(HttpStatus.BAD_REQUEST, message)

    class PartnerWithdrawn(
        message: String = "탈퇴한 사용자와는 채팅할 수 없습니다.",
    ) : ChatException(HttpStatus.FORBIDDEN, message)

    class NotAllowed(
        message: String = "해당 상대와는 1:1 채팅을 할 수 없습니다.",
    ) : ChatException(HttpStatus.FORBIDDEN, message)

    class Blocked(
        message: String = "차단한 사용자 또는 나를 차단한 사용자와는 메시지를 주고받을 수 없습니다.",
    ) : ChatException(HttpStatus.FORBIDDEN, message)

    class SelfBlock(
        message: String = "자신은 차단할 수 없습니다.",
    ) : ChatException(HttpStatus.BAD_REQUEST, message)

    class NotBlockable(
        message: String = "학생·선생님 간 채팅 상대나 학생회 상담 상대만 차단할 수 있습니다.",
    ) : ChatException(HttpStatus.FORBIDDEN, message)

    class MessageNotFound(
        message: String = "해당 메시지를 찾을 수 없습니다.",
    ) : ChatException(HttpStatus.NOT_FOUND, message)

    class OwnMessageReport(
        message: String = "내가 보낸 메시지는 신고할 수 없습니다.",
    ) : ChatException(HttpStatus.BAD_REQUEST, message)

    class AlreadyReported(
        message: String = "이미 신고한 메시지입니다.",
    ) : ChatException(HttpStatus.CONFLICT, message)

    class ReportNotFound(
        message: String = "해당 채팅 신고를 찾을 수 없습니다.",
    ) : ChatException(HttpStatus.NOT_FOUND, message)

    class InappropriateContent(
        message: String = "부적절한 표현이 포함되어 있어 메시지를 보낼 수 없습니다. 내용을 수정해주세요.",
    ) : ChatException(HttpStatus.BAD_REQUEST, message)

    class InvalidReportProcess(
        message: String = "메시지 숨김은 처리 완료(RESOLVED)와 함께만 요청할 수 있습니다.",
    ) : ChatException(HttpStatus.BAD_REQUEST, message)
}
