package com.example.taekbaewatshongserver.domain.chat.controller

import com.example.taekbaewatshongserver.domain.chat.dto.request.ChatBlockRequest
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockListResponse
import com.example.taekbaewatshongserver.domain.chat.dto.response.ChatBlockResponse
import com.example.taekbaewatshongserver.domain.chat.service.ChatBlockService
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*

@Tag(name = ApiTags.CHAT)
@RestController
@RequestMapping("/chat/blocks")
class ChatBlockController(
    private val chatBlockService: ChatBlockService,
) {

    @Operation(
        summary = "사용자 차단",
        description = """
            채팅 상대를 차단한다. 학생↔선생님 채팅 상대, 학생↔학생회 학생(학생회 상담방 상대, 또는 둘 중 한 명이 지금 학생회)끼리만 차단할 수 있고, 관리자(ADMIN)가 낀 조합은 차단할 수 없다.

            - 차단은 양방향으로 막는다. 누가 차단했든 두 사람은 서로 메시지를 보내거나 새 채팅방을 만들 수 없다(403). 학생회 상담방에서도 같고, 챗봇의 학생회 연결에서도 서로 담당자로 연결되지 않는다. 기존 대화 기록은 남는다.
            - 채팅방 응답의 `blocked`(누가 차단했든 차단 중), `blockedByMe`(내가 차단함)로 상태를 표시한다.
            - 이미 차단한 상대면 200과 기존 차단을, 새로 차단하면 201을 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "새로 차단함"),
        ApiResponse(responseCode = "200", description = "이미 차단한 상대"),
        ApiResponse(
            responseCode = "400",
            description = "자기 자신을 차단. `userId`가 없으면 Spring 기본 오류 형식으로 응답한다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "자신은 차단할 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "차단할 수 없는 상대 (관리자가 낀 조합, 학생·선생님 간 채팅이 불가한 조합, 학생회와 관계없는 학생끼리, 탈퇴한 사용자)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "학생·선생님 간 채팅 상대나 학생회 상담 상대만 차단할 수 있습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 사용자",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "차단할 사용자를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PostMapping
    fun block(
        @AuthenticationPrincipal user: User,
        @RequestBody request: ChatBlockRequest,
    ): ResponseEntity<ChatBlockResponse> {
        val result = chatBlockService.block(user, request)
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(result.block)
    }

    @Operation(
        summary = "사용자 차단 해제",
        description = """
            내가 한 차단을 해제한다. 상대가 나를 차단한 것은 해제되지 않는다.

            - 차단하지 않은 상대여도 204를 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "해제 완료"),
    )
    @DeleteMapping("/{userId}")
    fun unblock(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "차단을 해제할 사용자 ID", example = "3")
        @PathVariable
        userId: Long,
    ): ResponseEntity<Unit> {
        chatBlockService.unblock(user, userId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "내 차단 목록 조회",
        description = "내가 차단한 사용자를 최근에 차단한 순으로 조회한다.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping
    fun getMyBlocks(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<ChatBlockListResponse> {
        val response = chatBlockService.getMyBlocks(user)
        return ResponseEntity.ok(response)
    }
}
