package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.kiosk.service.KioskArriveService
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskSessionService
import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelBulkCompleteRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelBulkCompleteResponse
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
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/parcel/kiosk")
class KioskArriveController(
    private val kioskArriveService: KioskArriveService,
) {

    @Operation(
        summary = "택배 일괄 도착 처리 (키오스크 기사 세션)",
        description = """
            `POST /parcel/kiosk/driver/scan`으로 연 기사 세션에서, 기사가 가져온 택배를 한 번에 도착 처리하고 가져온 기사를 함께 기록한다.

            - 택배마다 `PATCH /parcel/complete/bulk`와 같은 규칙으로 처리한다. 운송장 번호의 공백·하이픈은 무시하고, 같은 번호는 한 번만 처리한다.
              - 도착 대기(PENDING): 도착 처리하고 도착 알림을 보낸다.
              - 택배사 배송 완료로 자동 도착했지만 아직 스캔하지 않은 택배: 첫 스캔으로 기록한다. 도착 시각은 바꾸지 않고, 구역이 바뀌었을 때만 구역 배정 알림을 보낸다.
            - 두 경우 모두 세션의 기사가 그 택배를 가져온 기사로 기록된다.
            - `zone`을 주면 도착 처리한 택배 모두에 그 구역을 배정한다.
            - 일부가 실패해도 나머지는 처리한다. 실패한 운송장은 `failed`에 사유와 함께 담긴다.
              - `INVALID_INVOICE`: 공백·하이픈을 빼면 빈 값
              - `NOT_FOUND`: 등록되지 않은 운송장
              - `INVALID_STATUS`: 이미 스캔했거나 수령함
              - `LOCK_CONFLICT`: 다른 요청이 같은 택배를 처리하는 중. 다시 보내면 된다.
            - 결과는 요청 순서가 아니라 운송장 번호 순이다. 이 요청으로 세션이 3분 연장된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "처리 완료. 성공·실패를 건별로 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "`invoiceNumbers`가 비었거나 50개를 넘음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "한 번에 최대 50개까지 도착 처리할 수 있습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "401",
            description = "세션이 없거나 만료됨, 다른 키오스크의 세션, 기사 세션이 아님",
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
    @PatchMapping("/arrive")
    fun arrive(
        @AuthenticationPrincipal kiosk: User,
        @Parameter(description = "택배기사 QR 확인 때 받은 세션 토큰")
        @RequestHeader(name = KioskSessionService.HEADER, required = false)
        sessionToken: String?,
        @RequestBody @Valid request: ParcelBulkCompleteRequest,
    ): ResponseEntity<ParcelBulkCompleteResponse> {
        val response = kioskArriveService.arrive(kiosk, sessionToken, request)
        return ResponseEntity.ok(response)
    }
}
