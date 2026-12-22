package com.example.taekbaewatshongserver.domain.driver.controller

import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrCreateRequest
import com.example.taekbaewatshongserver.domain.driver.dto.request.DriverQrScanRequest
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverParcelListResponse
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrCreateResponse
import com.example.taekbaewatshongserver.domain.driver.dto.response.DriverQrScanResponse
import com.example.taekbaewatshongserver.domain.driver.service.DriverService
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

@Tag(name = ApiTags.DRIVER_QR)
@RestController
@RequestMapping("/qr")
class DriverController(
    private val driverService: DriverService,
) {

    @Operation(
        summary = "택배기사 QR 발급 (관리자·학생)",
        description = """
            택배기사 정보를 등록하고 그 기사를 식별하는 QR 코드를 발급한다. 관리자와 학생이 발급할 수 있다.

            - 호출할 때마다 새 기사와 새 QR 토큰(UUID)이 만들어진다. 같은 이름으로 다시 호출해도 기존 QR을 돌려주지 않는다.
            - `qrImageUrl`은 300×300 PNG 이미지의 data URL이므로 `<img src>`에 그대로 넣으면 된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "발급 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`driverName` 또는 `deliveryCompany`가 비어 있거나 255자를 넘음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "빈 이름", value = """{"message": "택배기사 이름을 입력해 주세요."}"""),
                        ExampleObject(name = "길이 초과", value = """{"message": "택배기사 이름은 255자 이하로 입력해 주세요."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "관리자나 학생이 아님 (선생님, 키오스크 계정 등)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAnyRole('ADMIN', 'STUDENT')")
    @PostMapping
    fun createQr(
        @Valid @RequestBody request: DriverQrCreateRequest,
    ): ResponseEntity<DriverQrCreateResponse> {
        val response = driverService.createQr(request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "택배기사 QR 스캔 (관리자)",
        description = """
            택배기사의 QR 코드를 스캔해 어느 기사가 언제 왔는지 기록한다.

            - 같은 QR을 여러 번 스캔하면 스캔할 때마다 기록이 따로 남는다.
            - 스캔한 관리자 계정도 함께 기록된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "스캔 기록 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`qrToken`이 비어 있음. 메시지는 Bean Validation 기본 문구다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "must not be blank"}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "관리자가 아님",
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
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/scan")
    fun scan(
        @AuthenticationPrincipal user: User,
        @Valid @RequestBody request: DriverQrScanRequest,
    ): ResponseEntity<DriverQrScanResponse> {
        val response = driverService.scan(user, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배기사의 택배 목록 조회 (학생생활안전부 관리자)",
        description = """
            택배기사 QR을 스캔한 뒤, 그 기사가 가져왔을 택배 중 도착 스캔이 필요한 것을 조회한다. 목록의 택배는 `PATCH /parcel/complete/bulk`로 한 번에 도착 처리한다.

            - 택배와 기사를 잇는 정보가 없어서 **기사와 같은 택배사의 택배**를 보여 준다. 같은 택배사 기사가 여러 명이면 모두 같은 목록을 본다.
            - 택배사 이름은 표기가 달라도 같은 택배사로 본다. 예: `CJ`, `cj`, `CJ택배`, `대한통운`, `CJ대한통운`. 띄어쓰기와 영문 대소문자는 무시한다.
            - 서버가 모르는 택배사(예: `쿠팡`)는 띄어쓰기를 지운 이름이 같은 택배만 보인다. 기사의 택배사를 모르는 이름으로 등록하면 학생이 다르게 적은 택배는 목록에 나오지 않는다.
            - 대상: 도착 전(PENDING) 택배와, 택배사 배송 완료로 자동 도착했지만 아직 스캔하지 않은 택배(`isAwaitingScan: true`)
            - 배송 단계와 관계없이 대상 택배를 모두 보여 준다. 배송 단계는 하루 두 번(12시·18시)만 갱신되어 실제보다 늦을 수 있기 때문이다. 그래서 아직 학교에 오지 않은 택배도 섞여 있다.
            - **목록 전체를 그대로 도착 처리하지 말 것.** 화면에서는 `isSuggested: true`인 택배만 기본으로 선택해 두고, 기사가 실제로 가져온 택배인지 확인한 뒤 보낸다.
            - 정렬: 등록 오래된 순
            - 학생 이름이 포함되므로 학생생활안전부 관리자만 조회할 수 있다. 택배기사 관리자(DRIVER)는 403이다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공. 대상 택배가 없으면 `parcels: []`"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 택배기사 ID",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "존재하지 않는 택배기사입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping("/{driverId}/parcels")
    fun getParcels(
        @Parameter(description = "택배기사 ID. QR 스캔 응답의 `driverId`", example = "1")
        @PathVariable
        driverId: Long,
    ): ResponseEntity<DriverParcelListResponse> {
        val response = driverService.getParcels(driverId)
        return ResponseEntity.ok(response)
    }
}
