package com.example.taekbaewatshongserver.domain.admin.controller

import com.example.taekbaewatshongserver.domain.admin.dto.response.AdminKioskListResponse
import com.example.taekbaewatshongserver.domain.admin.service.AdminKioskService
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.DefaultErrorResponse
import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/admin/kiosks")
class AdminKioskController(
    private val adminKioskService: AdminKioskService,
) {

    @Operation(
        summary = "키오스크 계정 목록 (학생생활안전부 관리자)",
        description = """
            탈퇴하지 않은 키오스크 계정(ADMIN + adminType KIOSK)을 만든 순서대로 조회한다.

            - 키오스크 계정은 `adminType: KIOSK`로 발급한 초대 코드로 가입해 만든다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공. 없으면 `kiosks: []`"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping
    fun getKiosks(): ResponseEntity<AdminKioskListResponse> = ResponseEntity.ok(adminKioskService.getKiosks())

    @Operation(
        summary = "키오스크 계정 비활성화 (학생생활안전부 관리자)",
        description = """
            분실·교체한 키오스크 계정을 탈퇴 처리한다. 되돌릴 수 없으며, 새 키오스크는 초대 코드로 다시 만든다.

            - 리프레시 토큰을 지우므로 다시 로그인하거나 토큰을 갱신할 수 없다.
            - 이미 발급된 액세스 토큰도 다음 요청부터 인증되지 않는다.
            - 그 키오스크에서 열려 있던 택배기사·수령자 세션도 함께 끝난다.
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
            description = "키오스크 계정이 아니거나 이미 비활성화됨",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "키오스크 계정을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @DeleteMapping("/{userId}")
    fun deactivate(@PathVariable userId: Long): ResponseEntity<Void> {
        adminKioskService.deactivate(userId)
        return ResponseEntity.noContent().build()
    }
}
