package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.kiosk.dto.request.KioskClaimRequest
import com.example.taekbaewatshongserver.domain.kiosk.dto.request.KioskClaimerScanRequest
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimableListResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskClaimerScanResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskClaimService
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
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
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/parcel/kiosk")
class KioskClaimController(
    private val kioskClaimService: KioskClaimService,
) {

    @Operation(
        summary = "수령 QR 확인 (키오스크)",
        description = """
            앱에서 `POST /parcel/claim-qr`로 발급한 수령 QR을 확인하고, 그 사람이 택배를 가져가는 세션을 연다.

            - QR은 이 요청에서 폐기된다. 세션이 열린 동안에는 택배가 여러 개여도 QR을 다시 보여 줄 필요가 없다.
            - 응답의 `sessionToken`을 이후 `GET /parcel/kiosk/claimable`, `PATCH /parcel/kiosk/claim`의 `X-Kiosk-Session` 헤더에 담는다.
            - `claimableCount`는 본인 택배와 대리 수령인으로 지정된 택배 중 도착(ARRIVED)한 것의 수다.
            - 세션은 마지막 요청 뒤 3분이 지나면 끝난다. 이 키오스크에서 열려 있던 이전 세션은 이 요청으로 끝난다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "확인 성공. 수령자 세션을 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "QR이 비어 있음 / 없거나 만료됐거나 이미 쓴 QR",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "QR 없음", value = """{"message": "수령 QR(qrToken)을 입력해 주세요."}"""),
                        ExampleObject(name = "유효하지 않은 QR", value = """{"message": "만료되었거나 유효하지 않은 수령 QR입니다. 앱에서 새 QR을 보여 주세요."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정(ADMIN + adminType KIOSK)이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_KIOSK')")
    @PostMapping("/claimer/scan")
    fun scanClaimerQr(
        @AuthenticationPrincipal kiosk: User,
        @RequestBody @Valid request: KioskClaimerScanRequest,
    ): ResponseEntity<KioskClaimerScanResponse> {
        val response = kioskClaimService.scanClaimerQr(kiosk, request.qrToken)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "가져갈 수 있는 택배 조회 (키오스크)",
        description = """
            수령자 세션의 사람이 지금 가져갈 수 있는 택배를 도착 순으로 조회한다. 본인 택배와 대리 수령인으로 지정된 택배 중 도착(ARRIVED)한 것이다.

            - 키오스크 화면은 여러 사람이 볼 수 있으므로 운송장 번호는 뒷 4자리만 준다(`maskedInvoiceNumber`).
            - 이 요청으로 세션이 3분 연장된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공. 없으면 `parcels: []`"),
        ApiResponse(
            responseCode = "401",
            description = "세션이 없거나 만료됨, 다른 키오스크의 세션, 수령자 세션이 아님. 액세스 토큰이 없거나 만료·위조돼도 401(`로그인이 필요합니다.`)이다",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "키오스크 세션이 없거나 만료되었습니다. QR을 다시 스캔해 주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정(ADMIN + adminType KIOSK)이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_KIOSK')")
    @GetMapping("/claimable")
    fun getClaimable(
        @AuthenticationPrincipal kiosk: User,
        @Parameter(description = "수령 QR 확인 때 받은 세션 토큰")
        @RequestHeader(name = KioskSessionService.HEADER, required = false)
        sessionToken: String?,
    ): ResponseEntity<KioskClaimableListResponse> {
        val response = kioskClaimService.getClaimable(kiosk, sessionToken)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배 일괄 회수 (키오스크)",
        description = """
            수령자 세션의 사람이 고른 택배를 한 번에 회수(CLAIMED) 처리한다. 앱의 본인 수령과 같은 수령 알림이 간다.

            - 택배마다 따로 처리한다. 일부가 실패해도 나머지는 회수되고, 실패한 택배는 `failed`에 사유와 함께 담긴다.
              - `NOT_FOUND`: 없는 택배
              - `NOT_ALLOWED`: 본인 택배도, 대리 수령인으로 지정된 택배도 아님
              - `INVALID_STATUS`: 도착(ARRIVED) 상태가 아님 (이미 회수됨 등)
            - 누가 가져갔는지(`claimedBy`)에는 세션의 사람이 기록된다.
            - 같은 ID는 한 번만 처리한다. 이 요청으로 세션이 3분 연장된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "처리 완료. 성공·실패를 건별로 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "`parcelIds`가 비었거나 50개를 넘음 / `parcelIds`에 null이 들어 있음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "개수 오류", value = """{"message": "택배는 1개 이상 50개 이하로 선택해 주세요."}"""),
                        ExampleObject(name = "null 원소", value = """{"message": "택배 ID에는 null을 넣을 수 없습니다."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "401",
            description = "세션이 없거나 만료됨, 다른 키오스크의 세션, 수령자 세션이 아님. 액세스 토큰이 없거나 만료·위조돼도 401(`로그인이 필요합니다.`)이다",
            content = [Content(schema = Schema(implementation = ErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정(ADMIN + adminType KIOSK)이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_KIOSK')")
    @PatchMapping("/claim")
    fun claim(
        @AuthenticationPrincipal kiosk: User,
        @Parameter(description = "수령 QR 확인 때 받은 세션 토큰")
        @RequestHeader(name = KioskSessionService.HEADER, required = false)
        sessionToken: String?,
        @RequestBody @Valid request: KioskClaimRequest,
    ): ResponseEntity<KioskClaimResponse> {
        val response = kioskClaimService.claim(kiosk, sessionToken, request)
        return ResponseEntity.ok(response)
    }
}
