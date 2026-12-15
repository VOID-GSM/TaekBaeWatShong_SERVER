package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class ChatbotException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class SessionNotFound(
        message: String = "해당 챗봇 상담을 찾을 수 없습니다.",
    ) : ChatbotException(HttpStatus.NOT_FOUND, message)

    class SessionNotActive(
        message: String = "이미 끝났거나 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요.",
    ) : ChatbotException(HttpStatus.CONFLICT, message)

    class QuestionInProgress(
        message: String = "이전 질문에 답변하는 중입니다. 답변을 받은 뒤 다시 질문해주세요.",
    ) : ChatbotException(HttpStatus.CONFLICT, message)

    class AlreadyHandedOff(
        message: String = "이미 다른 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요.",
    ) : ChatbotException(HttpStatus.CONFLICT, message)

    class NoAssignee(
        message: String = "지금 연결할 수 있는 담당자가 없습니다. 다른 연결 대상을 선택해주세요.",
    ) : ChatbotException(HttpStatus.CONFLICT, message)

    class CouncilHandoffNotAllowed(
        message: String = "학생회 연결은 DataGSM 계정으로 로그인한 학생만 이용할 수 있습니다.",
    ) : ChatbotException(HttpStatus.FORBIDDEN, message)
}
