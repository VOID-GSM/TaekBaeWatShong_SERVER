package com.example.taekbaewatshongserver.domain.admin.controller

import com.example.taekbaewatshongserver.domain.admin.dto.response.AdminLocalAccountListResponse
import com.example.taekbaewatshongserver.domain.admin.service.AdminLocalAccountService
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
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.ADMIN_ACCOUNT)
@RestController
@RequestMapping("/admin/local-accounts")
class AdminLocalAccountController(
    private val adminLocalAccountService: AdminLocalAccountService,
) {

    @Operation(
        summary = "이메일 가입 계정 찾기 (학생생활안전부 관리자)",
        description = """
            탈퇴하지 않은 이메일 가입(LOCAL) 계정을 이메일로 찾는다. 정확히 일치하는 주소만 찾으며, 부분 검색은 하지 않는다.

            - 이메일 가입은 이메일 소유를 확인하지 않는다. 같은 이메일의 LOCAL 계정이 있으면 소셜 로그인이 거부되므로, 그런 계정을 확인할 때 쓴다.
            - 소셜 로그인 계정과 탈퇴한 계정은 나오지 않는다. 없으면 `accounts: []`.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공. 0개 또는 1개"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping
    fun search(
        @Parameter(description = "찾을 로그인 이메일(정확히 일치)", example = "student@gsm.hs.kr")
        @RequestParam email: String,
    ): ResponseEntity<AdminLocalAccountListResponse> = ResponseEntity.ok(adminLocalAccountService.search(email))

    @Operation(
        summary = "이메일 가입 계정 비활성화 (학생생활안전부 관리자)",
        description = """
            이메일 가입(LOCAL) 계정을 회원 탈퇴와 같은 방식으로 처리한다. 되돌릴 수 없다.

            - 리프레시 토큰을 지우므로 다시 로그인하거나 토큰을 갱신할 수 없다. 이미 발급된 액세스 토큰도 다음 요청부터 인증되지 않는다.
            - 계정의 이메일은 겹치지 않는 값으로 바뀌므로, 그 이메일의 주인은 이후 소셜 로그인으로 새 계정을 만들 수 있다.
            - 관리자 계정과 자기 자신은 비활성화할 수 없다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "비활성화됨"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "이메일 가입 계정이 아니거나 이미 비활성화됨",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이메일 가입 계정을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "자기 자신, 관리자 계정, 또는 도착했지만 찾아가지 않은 택배가 있는 계정",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "자기 자신", value = """{"message": "자기 자신의 계정은 비활성화할 수 없습니다."}"""),
                        ExampleObject(name = "관리자 계정", value = """{"message": "관리자 계정은 이 기능으로 비활성화할 수 없습니다."}"""),
                        ExampleObject(
                            name = "도착한 택배",
                            value = """{"message": "도착했지만 아직 찾아가지 않은 택배가 있는 계정은 비활성화할 수 없습니다. 택배를 처리한 뒤 다시 시도해주세요."}""",
                        ),
                    ],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @DeleteMapping("/{userId}")
    fun deactivate(
        @AuthenticationPrincipal admin: User,
        @PathVariable userId: Long,
    ): ResponseEntity<Void> {
        adminLocalAccountService.deactivate(admin, userId)
        return ResponseEntity.noContent().build()
    }
}
