package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrScanRequest
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskDriverScanResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskDriverService
import com.example.taekbaewatshongserver.domain.user.entity.User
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
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/parcel/kiosk/driver")
class KioskDriverController(
    private val kioskDriverService: KioskDriverService,
) {

    @Operation(
        summary = "택배기사 QR 확인 (키오스크)",
        description = """
            택배기사가 보여 준 QR을 확인하고 그 기사로 작업하는 세션을 연다. 관리자 앱의 `POST /qr/scan`과 같은 규칙으로 기사를 찾는다.

            - 스캔 기록(`DriverScanLog`)에는 이 키오스크 계정이 스캔한 사람으로 남는다.
            - 응답의 `sessionToken`을 이후 도착 처리 요청의 `X-Kiosk-Session` 헤더에 담는다.
            - 세션은 마지막 요청 뒤 3분이 지나면 끝난다. 이 키오스크에서 열려 있던 이전 세션(기사·수령자 모두)은 이 요청으로 끝난다.
            - 작업을 마치면 `DELETE /parcel/kiosk/session`으로 바로 끝낸다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "확인 성공. 기사 세션을 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "`qrToken`이 비어 있음",
            content = [Content(schema = Schema(implementation = ErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정(ADMIN + adminType KIOSK)이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "발급된 적 없는 QR 토큰",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "유효하지 않은 QR 토큰입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_KIOSK')")
    @PostMapping("/scan")
    fun scanDriverQr(
        @AuthenticationPrincipal kiosk: User,
        @RequestBody @Valid request: DriverQrScanRequest,
    ): ResponseEntity<KioskDriverScanResponse> {
        val response = kioskDriverService.scanDriverQr(kiosk, request.qrToken)
        return ResponseEntity.ok(response)
    }
}
