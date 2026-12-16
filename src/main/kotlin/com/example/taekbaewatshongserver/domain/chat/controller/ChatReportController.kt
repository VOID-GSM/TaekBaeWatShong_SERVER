package com.example.taekbaewatshongserver.domain.chat.controller

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatMessageReportRequest
import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatReportProcessRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatMessageReportResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatReportListResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatReportResponse
import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportStatus
import com.example.taekbaewatshongserver.domain.chat.service.ChatReportService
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

@Tag(name = ApiTags.CHAT)
@RestController
@RequestMapping("/chat")
class ChatReportController(
    private val chatReportService: ChatReportService,
) {

    @Operation(
        summary = "채팅 메시지 신고",
        description = """
            참여한 채팅방에서 상대가 보낸 메시지를 신고한다. 같은 메시지는 한 번만 신고할 수 있다.

            - 신고해도 상대가 자동으로 차단되지 않는다. 차단은 `POST /chat/blocks`로 따로 요청한다.
            - 관리자가 신고를 확인하고 처리 완료·기각으로 처리한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "신고 접수"),
        ApiResponse(
            responseCode = "400",
            description = "내가 보낸 메시지를 신고, `detail`이 500자 초과. `reason`이 없거나 허용되지 않은 값이면 Spring 기본 오류 형식으로 응답한다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "내가 보낸 메시지는 신고할 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "참여하지 않은 채팅방의 메시지",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "본인이 참여한 채팅방만 이용할 수 있습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 메시지",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 메시지를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "이미 신고한 메시지",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 신고한 메시지입니다."}""")],
                ),
            ],
        ),
    )
    @PostMapping("/messages/{messageId}/reports")
    fun report(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "신고할 메시지 ID", example = "250")
        @PathVariable
        messageId: Long,
        @RequestBody @Valid request: ChatMessageReportRequest,
    ): ResponseEntity<ChatMessageReportResponse> {
        val response = chatReportService.report(user, messageId, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "채팅 신고 목록 조회 (학생생활안전부 관리자)",
        description = """
            접수된 채팅 신고를 최근에 접수된 순으로 조회한다. 신고된 메시지는 숨긴 뒤에도 원래 내용으로 내려간다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`status`가 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping("/reports")
    fun getReports(
        @Parameter(description = "처리 상태 필터 (생략 시 전체)", example = "RECEIVED")
        @RequestParam(required = false)
        status: ChatReportStatus?,
    ): ResponseEntity<ChatReportListResponse> {
        val response = chatReportService.getReports(status)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "채팅 신고 상세 조회 (학생생활안전부 관리자)",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 채팅 신고를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping("/reports/{reportId}")
    fun getReport(
        @Parameter(description = "채팅 신고 ID", example = "1")
        @PathVariable
        reportId: Long,
    ): ResponseEntity<ChatReportResponse> {
        val response = chatReportService.getReport(reportId)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "채팅 신고 처리 (학생생활안전부 관리자)",
        description = """
            신고의 처리 상태를 바꾸고, 필요하면 신고된 메시지를 숨긴다. 상태는 다시 바꿀 수 있다.

            - RECEIVED로 되돌리면 처리 전 상태가 되어 `processedByName`·`processedAt`이 null로 바뀐다.
            - `hideMessage`는 `status`가 RESOLVED일 때만 true로 보낼 수 있다. 숨긴 메시지는 되돌릴 수 없다.
            - 숨긴 메시지는 참여자에게 "관리자에 의해 가려진 메시지입니다."로 보이고(`hidden = true`), 방의 마지막 메시지였다면 채팅방 미리보기도 바뀐다.
            - 이미 받은 실시간 이벤트는 바뀌지 않으므로, 앱은 메시지를 다시 조회할 때 숨김이 반영된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "처리 성공"),
        ApiResponse(
            responseCode = "400",
            description = "RESOLVED가 아닌데 메시지 숨김을 요청. `status`가 없거나 허용되지 않은 값이면 Spring 기본 오류 형식으로 응답한다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "메시지 숨김은 처리 완료(RESOLVED)와 함께만 요청할 수 있습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 채팅 신고를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PatchMapping("/reports/{reportId}")
    fun process(
        @AuthenticationPrincipal admin: User,
        @Parameter(description = "채팅 신고 ID", example = "1")
        @PathVariable
        reportId: Long,
        @RequestBody request: ChatReportProcessRequest,
    ): ResponseEntity<ChatReportResponse> {
        val response = chatReportService.process(admin, reportId, request)
        return ResponseEntity.ok(response)
    }
}
