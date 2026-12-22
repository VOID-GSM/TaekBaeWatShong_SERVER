package com.example.taekbaewatshongserver.domain.report.controller

import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatRoomResponse
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportCreateRequest
import com.example.taekbaewatshongserver.domain.report.dto.request.ReportProgressUpdateRequest
import com.example.taekbaewatshongserver.domain.report.dto.response.*
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.service.ReportService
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

@Tag(name = ApiTags.REPORT)
@RestController
@RequestMapping("/report")
class ReportController(
    private val reportService: ReportService,
) {

    @Operation(
        summary = "분실 신고 접수",
        description = """
            본인이 등록한 택배에 대해 분실 신고를 접수한다. 접수된 신고는 RECEIVED(접수) 상태로 시작한다.

            - 택배 한 건당 분실 신고는 하나만 할 수 있다.
            - 접수되면 탈퇴하지 않은 학생생활안전부 관리자(ADMIN, 유형 STAFF) 모두에게 `REPORT_CREATED` 알림이 생성되고 푸시가 간다(신고자 본인 제외). 택배기사·키오스크 계정과 VOID 팀 계정에는 가지 않는다. 푸시 `data`에는 `reportId`가 담긴다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "접수 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`content`가 비어 있거나 1000자를 넘음 / `invoiceNumber`가 비어 있음 (공백·하이픈뿐인 경우 포함) (`ErrorResponse`) / `lostEstimatedAt` 날짜 형식이 잘못되는 등 요청 본문을 읽을 수 없음 (`DefaultErrorResponse`)",
            content = [
                Content(
                    schema = Schema(oneOf = [ErrorResponse::class, DefaultErrorResponse::class]),
                    examples = [
                        ExampleObject(name = "빈 설명", value = """{"message": "분실 상황 설명을 입력해 주세요."}"""),
                        ExampleObject(name = "설명 길이 초과", value = """{"message": "분실 상황 설명은 1000자 이하로 입력해 주세요."}"""),
                        ExampleObject(name = "빈 운송장 번호", value = """{"message": "운송장 번호를 입력해 주세요."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "본인이 등록한 택배가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "해당 운송장 번호로 등록된 택배가 없음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 운송장 번호의 택배를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "이미 분실 신고된 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 분실 신고된 택배입니다."}""")],
                ),
            ],
        ),
    )
    @PostMapping
    fun createReport(
        @AuthenticationPrincipal user: User,
        @Valid @RequestBody request: ReportCreateRequest,
    ): ResponseEntity<ReportCreateResponse> {
        val response = reportService.createReport(user, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "내 분실 신고 목록 조회",
        description = "로그인한 사용자가 접수한 분실 신고를 접수 최신순으로 조회한다.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping("/me")
    fun getMyReports(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<MyReportListResponse> {
        val response = reportService.getMyReports(user)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "분실 신고 상세 조회",
        description = """
            분실 신고 한 건을 조회한다.

            - 신고자 본인 또는 학생생활안전부 관리자(`ADMIN_STAFF` 권한)만 조회할 수 있다.
            - VOID 팀 계정은 adminType이 STAFF여도 학생생활안전부가 아니므로 본인이 접수한 신고만 조회할 수 있다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "403",
            description = "본인의 신고가 아니고 학생생활안전부 관리자도 아님 (VOID 팀·택배기사·키오스크 계정 포함)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 분실 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 분실 신고를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @GetMapping("/{reportId}")
    fun getReport(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "분실 신고 ID", example = "1")
        @PathVariable
        reportId: Long,
    ): ResponseEntity<ReportDetailResponse> {
        val response = reportService.getReport(user, reportId)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "전체 분실 신고 조회 (학생생활안전부 관리자)",
        description = """
            모든 사용자의 분실 신고를 접수 최신순으로 조회한다. `progress`로 진행 상태를 거를 수 있다.

            - `chatRoomId`가 있으면 관리자가 이 신고로 채팅을 시작한 상태(채팅 요청)다. 없으면 `POST /report/{reportId}/chat`으로 시작한다.
            - `reporterRole`이 TEACHER면 학번(`studentNumber`) 대신 "선생님"으로 표시한다.
            - `reporterRole`이 STUDENT여도 `studentNumber`가 null일 수 있다. 학번은 DataGSM 로그인과 이메일 가입에서만 채워지므로, Google로 가입한 학생은 학번 없이 이름만 표시한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`progress`가 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님 (VOID 팀 계정 포함)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping
    fun getAllReports(
        @Parameter(description = "진행 상태 필터 (생략 시 전체)", example = "RECEIVED")
        @RequestParam(required = false)
        progress: ReportProgress?,
    ): ResponseEntity<ReportListResponse> {
        val response = reportService.getAllReports(progress)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "분실 신고 진행 상태 변경 (학생생활안전부 관리자)",
        description = """
            분실 신고의 진행 상태를 바꾼다. 상태 순서에 제한은 없어 DONE에서 다시 IN_PROGRESS로 되돌릴 수도 있다.

            - 변경 시각이 `updatedAt`에 기록된다.
            - 상태가 실제로 바뀌면 신고자에게 `REPORT_PROGRESS_CHANGED` 알림이 생성되고 푸시가 간다. 푸시 `data`에는 `reportId`가 담긴다.
            - 알림이 만들어지기 전에 상태를 다시 바꾸면 중간 상태 알림은 건너뛰고 최신 상태 알림만 간다.
            - 지금과 같은 상태를 보내면 아무것도 바꾸지 않고(`updatedAt` 포함) 알림도 보내지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "변경 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`progress`가 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님 (VOID 팀 계정 포함)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 분실 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 분실 신고를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PatchMapping("/{reportId}/progress")
    fun updateProgress(
        @Parameter(description = "분실 신고 ID", example = "1")
        @PathVariable
        reportId: Long,
        @RequestBody request: ReportProgressUpdateRequest,
    ): ResponseEntity<ReportProgressResponse> {
        val response = reportService.updateProgress(reportId, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "분실 신고로 1:1 채팅 시작 (학생생활안전부 관리자)",
        description = """
            분실 신고자와의 1:1 채팅방을 열고 신고에 연결한다. 연결된 채팅방 ID는 신고 목록·상세·내 신고의 `chatRoomId`로 내려간다.

            - 신고자와의 채팅방이 이미 있으면 새로 만들지 않고 그 방을 연결한다.
            - 이미 이 관리자와 연결된 신고면 연결된 방을 그대로 반환한다.
            - 다른 관리자가 이미 채팅을 시작한 신고면 409를 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "채팅방을 새로 만들어 연결함"),
        ApiResponse(responseCode = "200", description = "이미 있던 채팅방을 연결했거나 반환함"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자가 아니거나(VOID 팀 계정 포함), 신고자와 채팅할 수 없음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 상대와는 1:1 채팅을 할 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 분실 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 분실 신고를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "다른 관리자가 이미 채팅을 시작한 신고",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "다른 관리자가 이미 채팅을 시작한 분실 신고입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PostMapping("/{reportId}/chat")
    fun startChat(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "분실 신고 ID", example = "1")
        @PathVariable
        reportId: Long,
    ): ResponseEntity<ChatRoomResponse> {
        val result = reportService.startChat(user, reportId)
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(result.room)
    }
}
