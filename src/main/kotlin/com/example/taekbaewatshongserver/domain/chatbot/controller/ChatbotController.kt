package com.example.taekbaewatshongserver.domain.chatbot.controller

import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotHandoffRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.request.ChatbotMessageSendRequest
import com.example.taekbaewatshongserver.domain.chatbot.dto.response.*
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotHandoffService
import com.example.taekbaewatshongserver.domain.chatbot.service.ChatbotService
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.DefaultErrorResponse
import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*

@Tag(name = ApiTags.CHATBOT)
@RestController
@RequestMapping("/chatbot")
class ChatbotController(
    private val chatbotService: ChatbotService,
    private val chatbotHandoffService: ChatbotHandoffService,
) {

    @Operation(
        summary = "새 챗봇 상담 시작",
        description = """
            새 챗봇 상담을 시작한다. 학생(STUDENT)만 쓸 수 있다.

            - 진행 중(ACTIVE)인 기존 상담은 모두 CLOSED로 바뀐다. 학생 한 명에게 진행 중인 상담은 하나뿐이다.
            - 담당자에게 연결된(HANDED_OFF) 상담과 연결된 채팅방은 그대로 남는다.
            - 인사말은 저장하지 않는다. 앱이 고정 문구로 보여준다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "상담 시작 (`status` ACTIVE, `handoffAvailable` true)"),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아님 (선생님·관리자)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @PostMapping("/sessions")
    fun createSession(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<ChatbotSessionResponse> {
        val response = chatbotService.createSession(user)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "진행 중인 챗봇 상담 조회",
        description = """
            진행 중(ACTIVE)인 챗봇 상담을 조회한다. 앱을 다시 열었을 때 이어서 상담하려면 이 API로 상담 ID를 받는다.

            - 진행 중인 상담이 없으면 `session`이 null이다(404가 아님). 이때 `새 챗봇 상담 시작` API를 호출한다.
            - 담당자에게 연결된(HANDED_OFF) 상담은 진행 중이 아니므로 나오지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아님 (선생님·관리자)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @GetMapping("/sessions/active")
    fun getActiveSession(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<ChatbotActiveSessionResponse> {
        val response = chatbotService.getActiveSession(user)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "챗봇 상담 메시지 조회",
        description = """
            챗봇 상담의 메시지를 **오래된 순**으로 모두 조회한다. 페이지네이션은 없다.

            - 상담 상태와 상관없이(CLOSED·HANDED_OFF 포함) 조회할 수 있다.
            - 본인의 상담만 조회할 수 있다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아니거나 본인의 상담이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 상담",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 챗봇 상담을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @GetMapping("/sessions/{sessionId}/messages")
    fun getMessages(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "챗봇 상담 ID", example = "1")
        @PathVariable
        sessionId: Long,
    ): ResponseEntity<ChatbotMessageListResponse> {
        val response = chatbotService.getMessages(user, sessionId)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "챗봇에게 질문하기",
        description = """
            진행 중인 상담에 질문을 보내고 챗봇 답변을 받는다. 답변이 나올 때까지 기다리는 동기 API라 기본 설정에서 최대 약 25초 걸린다. 앱의 요청 타임아웃을 이보다 길게 잡는다.

            - 질문 앞뒤 공백은 제거되어 저장된다.
            - 학생 한 명은 한 번에 질문 하나만 보낼 수 있다. 이전 질문의 답변을 받기 전에 또 보내면 409이고, 그 질문은 저장되지 않는다.
            - 챗봇은 로그인한 학생 본인의 택배·분실 신고만 조회해서 답한다.
            - **챗봇이 답하지 못해도 실패가 아니라 201이다.** 이때 `reply.fallbackReason`에 이유가 있고, `reply.content`는 고정 안내 문구이고 `reply.handoffSuggestion`은 항상 값이 있다(앱은 담당자 연결 버튼을 보여준다). 보통 `{ "target": null, "summary": null }`이지만, 같은 질문을 처리하던 중 챗봇이 이미 연결을 권한 뒤 실패했으면 그때 고른 `target`과 `summary`가 그대로 온다.

            | `reply.fallbackReason` | 상황 |
            |---|---|
            | `NOT_CONFIGURED` | 서버에 챗봇이 설정되지 않음 |
            | `DAILY_LIMIT` | 오늘 질문 한도를 모두 사용함 |
            | `RATE_LIMITED` | 외부 AI 서비스 요청 한도 초과, 또는 서비스 전체의 하루 AI 호출 한도 소진(UTC 자정에 초기화) |
            | `TIMEOUT` | 응답 시간 초과 |
            | `UPSTREAM_ERROR` | 외부 AI 서비스 오류 |
            | `INVALID_RESPONSE` | 외부 AI 서비스 응답 형식 오류 |
            | `TOOL_LIMIT` | 정해진 횟수 안에 답변을 끝내지 못함 |

            - 챗봇이 담당자 연결을 권하면 `reply.handoffSuggestion`에 대상과 요약이 온다. 학생이 버튼을 눌러 `담당자에게 연결` API를 호출해야 실제로 연결된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "질문 저장 및 답변(또는 대체 답변) 저장 성공"),
        ApiResponse(
            responseCode = "400",
            description = "질문이 비어 있거나 500자를 넘음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "빈 질문", value = """{"message": "질문 내용을 입력해주세요."}"""),
                        ExampleObject(name = "500자 초과", value = """{"message": "질문은 500자까지 입력할 수 있습니다."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아니거나 본인의 상담이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 상담",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 챗봇 상담을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "진행 중이 아닌 상담(이미 종료됐거나 담당자에게 연결됨), 또는 이전 질문에 아직 답변하는 중",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "진행 중이 아닌 상담", value = """{"message": "이미 끝났거나 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요."}"""),
                        ExampleObject(name = "답변하는 중", value = """{"message": "이전 질문에 답변하는 중입니다. 답변을 받은 뒤 다시 질문해주세요."}"""),
                    ],
                ),
            ],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @PostMapping("/sessions/{sessionId}/messages")
    fun sendMessage(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "챗봇 상담 ID", example = "1")
        @PathVariable
        sessionId: Long,
        @RequestBody @Valid request: ChatbotMessageSendRequest,
    ): ResponseEntity<ChatbotReplyResponse> {
        val response = chatbotService.sendMessage(user, sessionId, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "연결할 수 있는 담당자 조회",
        description = """
            연결 대상별로 지금 연결할 수 있는 담당자의 ID와 이름을 조회한다. 학생회처럼 담당자가 여러 명일 때 학생이 고르게 한다.

            - 본인과 차단 관계인 담당자는 나오지 않는다. 담당자가 없으면 빈 배열이다(404가 아님).
            - 학생회(STUDENT_COUNCIL)는 DataGSM 계정으로 로그인한 학생만 조회할 수 있다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`target`이 없거나 잘못된 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아니거나, DataGSM 계정이 아닌 학생의 학생회 조회",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "학생회 연결은 DataGSM 계정으로 로그인한 학생만 이용할 수 있습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @GetMapping("/handoff/assignees")
    fun getAssignees(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "연결 대상", example = "STUDENT_COUNCIL")
        @RequestParam
        target: ChatbotHandoffTarget,
    ): ResponseEntity<ChatbotAssigneeListResponse> {
        val response = chatbotHandoffService.getAssignees(user, target)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "담당자에게 연결",
        description = """
            챗봇 상담을 학생부(학생생활안전부 선생님), 학생회, VOID(서비스 문의) 담당자와의 1:1 채팅방으로 연결한다.

            - `assigneeId`로 담당자를 직접 고를 수 있다. 지금 연결할 수 없는 담당자면 409다.
            - 생략하면 서버가 고른다. 같은 대상의 담당자와 이미 채팅방이 있으면 그 담당자에게, 없으면 최근 연결이 가장 적은 담당자에게 연결한다.
            - 연결되면 학생 이름으로 `[챗봇 상담 요약]` 메시지가 채팅방에 전송되고, 상담은 HANDED_OFF가 된다. 요약의 욕설 등 부적절한 표현은 거부하지 않고 `*`로 가려서 보낸다.
            - 이미 같은 대상에게 연결된 상담이면 새로 연결하지 않고 기존 채팅방을 돌려준다(`alreadyHandedOff` true, 요약 메시지 재전송 없음). 단, `assigneeId`로 다른 담당자를 고르면 409다.
            - 학생회 연결은 DataGSM 계정으로 로그인한 학생만 쓸 수 있다.
            - 학생회 상담방(`room.type` COUNCIL)에서는 서로의 학번이 보이지 않는다.
            - 앱은 `room.id`로 기존 채팅 화면을 연다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "연결 성공 (이미 같은 대상에게 연결된 경우도 200)"),
        ApiResponse(
            responseCode = "400",
            description = "`target`이 없거나 잘못된 값이거나 JSON이 깨짐(Spring 기본 본문), 또는 요약이 900자를 넘음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(name = "요약 900자 초과", value = """{"message": "상담 요약은 900자까지 입력할 수 있습니다."}""")],
                ),
                Content(schema = Schema(implementation = DefaultErrorResponse::class)),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생이 아니거나 본인의 상담이 아님(사유 문구 없음), 또는 DataGSM 계정이 아닌 학생의 학생회 연결 요청",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(
                            name = "학생회 연결 불가",
                            value = """{"message": "학생회 연결은 DataGSM 계정으로 로그인한 학생만 이용할 수 있습니다."}""",
                        ),
                    ],
                ),
                Content(schema = Schema(implementation = DefaultErrorResponse::class)),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 상담",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 챗봇 상담을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "종료된(CLOSED) 상담, 이미 다른 대상이나 다른 담당자에게 연결된 상담, 또는 연결할 수 있는 담당자가 없음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "종료된 상담", value = """{"message": "이미 끝났거나 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요."}"""),
                        ExampleObject(name = "다른 대상에게 연결됨", value = """{"message": "이미 학생부 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요."}"""),
                        ExampleObject(name = "다른 담당자에게 연결됨", value = """{"message": "이미 다른 담당자에게 연결된 상담입니다. 새 상담을 시작해주세요."}"""),
                        ExampleObject(name = "담당자 없음", value = """{"message": "지금 연결할 수 있는 학생회 담당자가 없습니다. 다른 연결 대상을 선택해주세요."}"""),
                    ],
                ),
            ],
        ),
    )
    @PreAuthorize("hasRole('STUDENT')")
    @PostMapping("/sessions/{sessionId}/handoff")
    fun handoff(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "챗봇 상담 ID", example = "1")
        @PathVariable
        sessionId: Long,
        @RequestBody @Valid request: ChatbotHandoffRequest,
    ): ResponseEntity<ChatbotHandoffResponse> {
        val response = chatbotHandoffService.handoff(user, sessionId, request)
        return ResponseEntity.ok(response)
    }
}
