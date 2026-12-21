package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.DefaultErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/parcel/kiosk/session")
class KioskSessionController(
    private val kioskSessionService: KioskSessionService,
) {

    @Operation(
        summary = "키오스크 세션 종료 (키오스크)",
        description = """
            QR 확인으로 연 택배기사·수령자 세션을 바로 끝낸다. 작업을 마쳤을 때, "처음으로" 버튼, 입력 없음 타임아웃 때 호출한다.

            - 세션 토큰은 `X-Kiosk-Session` 헤더로 보낸다.
            - 헤더가 없거나, 이미 끝났거나 만료된 세션이어도 204다.
            - 다른 키오스크가 연 세션은 닫지 않는다(그래도 204).
            - 세션은 마지막 요청 뒤 3분이 지나면 저절로 끝나고, 같은 키오스크에서 새 QR을 확인해도 이전 세션은 끝난다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "종료됨"),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정(ADMIN + adminType KIOSK)이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_KIOSK')")
    @DeleteMapping
    fun closeSession(
        @AuthenticationPrincipal kiosk: User,
        @Parameter(description = "QR 확인 때 받은 세션 토큰")
        @RequestHeader(name = KioskSessionService.HEADER, required = false)
        sessionToken: String?,
    ): ResponseEntity<Void> {
        kioskSessionService.close(kiosk, sessionToken)
        return ResponseEntity.noContent().build()
    }
}
