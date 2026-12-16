package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelClaimQrResponse
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelClaimQrService
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.DefaultErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

// 키오스크 계정은 ROLE_* 권한이 없으므로 아래 게이트에서 막힌다.
@Tag(name = ApiTags.PARCEL)
@RestController
@RequestMapping("/parcel/claim-qr")
class ParcelClaimQrController(
    private val parcelClaimQrService: ParcelClaimQrService,
) {

    @Operation(
        summary = "내 수령 QR 발급",
        description = """
            택배함 키오스크에서 택배를 가져갈 때 보여 줄 개인 QR을 발급한다. 키오스크는 이 QR로 누가 가져갔는지 기록한다.

            - QR은 **5분 뒤 만료된다.** 앱은 QR 화면을 열 때 호출하고, 화면이 열려 있는 동안 `expiresInSeconds`가 지나기 전에 다시 호출해 QR을 바꾼다.
            - QR은 사용자마다 하나다. 다시 호출하면 **이전 QR은 바로 쓸 수 없게 된다.**
            - QR 하나로 택배를 **한 번만** 수령할 수 있다. 수령하면 바로 폐기되므로, 여러 개를 가져갈 때는 택배마다 새로 발급한다.
            - 본인 택배와, 주인이 나를 대리 수령인으로 지정한 택배(`PATCH /parcel/{parcelId}/delegate`)를 수령할 수 있다.
            - `qrImageUrl`은 300×300 PNG 이미지의 data URL이므로 `<img src>`에 그대로 넣으면 된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "발급 성공"),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정은 발급할 수 없음",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @PostMapping
    fun issue(@AuthenticationPrincipal user: User): ResponseEntity<ParcelClaimQrResponse> {
        val response = parcelClaimQrService.issue(user)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }
}
