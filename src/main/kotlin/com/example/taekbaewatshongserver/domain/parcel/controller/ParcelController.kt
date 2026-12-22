package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.parcel.dto.request.*
import com.example.taekbaewatshongserver.domain.parcel.dto.response.*
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelEditService
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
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

@Tag(name = ApiTags.PARCEL)
@RestController
@RequestMapping("/parcel")
class ParcelController(
    private val parcelService: ParcelService,
    private val parcelEditService: ParcelEditService,
) {

    @Operation(
        summary = "택배 등록",
        description = """
            로그인한 사용자가 받을 택배를 운송장 번호로 등록한다. 등록된 택배는 PENDING(도착 예정) 상태로 시작한다.
            단, 택배사에서 이미 배송 완료로 조회되면 자동 배송 조회로 도착 처리된 택배와 같은 상태로 등록된다.

            - 운송장 번호의 공백과 하이픈(–, － 같은 대시 문자 포함), 제로폭 공백 같은 보이지 않는 서식 문자는 지우고 저장한다. 응답의 `invoiceNumber`는 지운 뒤의 값이라 보낸 값과 다를 수 있다.
            - 택배사·운송장 번호는 스마트택배 API로 검증한다. API 장애이거나 조회를 지원하지 않는 택배사면 검증을 건너뛰고 등록한다.
            - 택배사에서 이미 배송 완료된 운송장(학교에 도착한 뒤 늦게 등록한 택배)도 등록할 수 있다. 이때 응답은 `status`=ARRIVED, `deliveryStage`=DELIVERED, `arrivedAt`=등록 시각, `zone`=null이고, 관리자·키오스크 스캔을 기다린다. 첫 스캔은 도착 시각을 바꾸지 않고 구역만 기록한다.
            - 택배사에 아직 배송 정보가 없는 운송장도 등록할 수 있다. 이때 `deliveryStage`는 null이다.
            - `alias`를 비우면 사용자 이름이 별칭으로 저장된다.
            - 등록하면 본인에게 `REGISTERED` 알림이 생성된다. 배송 완료로 등록된 택배는 자동 배송 조회와 같이 `ARRIVED` 알림도 함께 생성된다(두 알림의 생성 순서는 보장하지 않는다).
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "등록 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`deliveryCompany`가 비어 있음 / `deliveryCompany`·`invoiceNumber`·`alias`가 255자를 넘음 / 운송장 번호가 비어 있거나(공백·하이픈뿐인 경우 포함), 유효하지 않거나 배송 조회가 되지 않는 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "빈 택배사", value = """{"message": "택배사를 입력해 주세요."}"""),
                        ExampleObject(name = "길이 초과", value = """{"message": "별칭은 255자 이하로 입력해 주세요."}"""),
                        ExampleObject(name = "빈 운송장 번호", value = """{"message": "운송장 번호를 입력해 주세요."}"""),
                        ExampleObject(name = "조회 실패", value = """{"message": "유효하지 않은 운송장 번호이거나 조회할 수 없는 택배입니다."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "이미 등록된 운송장 번호(다른 사용자가 등록한 경우 포함)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "중복 등록", value = """{"message": "이미 등록된 운송장 번호입니다."}"""),
                    ],
                ),
            ],
        ),
    )
    @PostMapping
    fun registerParcel(
        @AuthenticationPrincipal user: User,
        @Valid @RequestBody request: ParcelRegisterRequest,
    ): ResponseEntity<ParcelResponse> {
        val response = parcelService.registerParcel(user, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "전체 택배 조회 (학생생활안전부 관리자)",
        description = """
            모든 사용자의 택배를 등록 최신순으로 조회한다.

            - `status`를 생략하면 PENDING·ARRIVED 전체와 **최근 3일 이내에 수령한** CLAIMED 택배를 함께 반환한다.
            - `status=CLAIMED`도 최근 3일 이내 수령 건만 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`status`가 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping
    fun getAllParcels(
        @Parameter(description = "택배 상태 필터 (생략 시 전체)", example = "ARRIVED")
        @RequestParam(required = false)
        status: ParcelStatus?,
    ): ResponseEntity<ParcelListResponse> {
        val response = parcelService.getAllParcels(status)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "내 택배 조회",
        description = """
            로그인한 사용자가 등록한 택배를 등록 최신순으로 조회한다.

            - `status`를 생략하면 PENDING·ARRIVED 전체와 **최근 3일 이내에 수령한** CLAIMED 택배를 함께 반환한다.
            - `status=CLAIMED`도 최근 3일 이내 수령 건만 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`status`가 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @GetMapping("/me")
    fun getMyParcels(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 상태 필터 (생략 시 전체)", example = "PENDING")
        @RequestParam(required = false)
        status: ParcelStatus?,
    ): ResponseEntity<ParcelListResponse> {
        val response = parcelService.getMyParcels(user, status)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배 도착 처리 (학생생활안전부 관리자)",
        description = """
            운송장 바코드를 스캔해 택배를 ARRIVED(도착 완료) 상태로 바꾸고 도착 시각을 기록한다.

            - 운송장 번호의 공백과 하이픈(대시 문자 포함)은 지우고 비교한다.
            - 택배사 조회로는 아직 배송 중이어도 스캔하면 도착 처리되고 `deliveryStage`는 DELIVERED가 된다.
            - 스캔하지 않아도 택배사에서 배송 완료로 조회되면 자동으로 ARRIVED가 된다. 이 택배는 한 번 더 스캔해 구역을 배정할 수 있고, 도착 시각은 바뀌지 않는다.
            - 이미 스캔했거나 수령한 택배는 처리할 수 없다.
            - `zone`을 함께 보내면 보관 구역도 바로 배정한다. 생략하면 구역은 비어 있는 채로 남는다.
            - 처리하면 택배 주인에게 `ARRIVED` 알림이 생성된다. 자동으로 도착한 택배를 스캔하면 구역이 바뀌었을 때만 `ZONE_ASSIGNED` 알림이 생성된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "도착 처리 성공. 변경된 택배 정보를 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "운송장 번호가 비어 있음 (공백·하이픈뿐인 경우 포함). 권한 확인 뒤에 검사하므로 관리자가 아니면 403이 먼저 난다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "운송장 번호를 입력해 주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "해당 운송장 번호로 등록된 택배가 없음. 괄호 안에는 공백·하이픈을 지우기 전, 보낸 값 그대로를 보여 준다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 운송장 번호의 택배를 찾을 수 없습니다. (1234-5678-9012)"}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "이미 스캔으로 도착 처리됐거나 수령 완료됨",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "도착 대기(PENDING) 상태의 택배만 스캔 완료할 수 있습니다. (현재 상태: ARRIVED)"}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PatchMapping("/complete")
    fun completeParcelScan(
        @RequestBody request: ParcelCompleteRequest,
    ): ResponseEntity<ParcelResponse> {
        val response = parcelService.completeParcelScan(request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배 일괄 도착 처리 (학생생활안전부 관리자)",
        description = """
            택배기사의 택배 목록(`GET /qr/{driverId}/parcels`)에서 고른 여러 택배를 한 번에 도착 처리한다.

            - 택배마다 `PATCH /parcel/complete`와 같은 규칙을 적용한다. 도착 전(PENDING) 택배는 ARRIVED가 되고 주인에게 `ARRIVED` 알림이 생성된다.
            - 택배사 배송 완료로 자동 도착한 택배는 첫 스캔으로 기록하고 도착 시각은 바꾸지 않는다. 구역이 바뀌었을 때만 `ZONE_ASSIGNED` 알림이 생성된다.
            - `zone`을 보내면 처리한 모든 택배에 같은 구역을 배정한다.
            - **일부가 실패해도 나머지는 처리한다.** 처리하지 못한 운송장은 `failed`에 사유와 함께 담기고, 응답은 200이다.
            - 택배마다 따로 저장한다. 다른 요청이 같은 택배를 처리하고 있어 잠금을 얻지 못하면 그 운송장만 `LOCK_CONFLICT`로 실패하고, 앞서 처리한 택배는 그대로 도착 상태로 남는다.
            - 운송장 번호의 공백과 하이픈(대시 문자 포함)은 지우고 비교한다. 지운 값이 같은 운송장은 한 번만 처리한다.
            - 한 번에 최대 50개까지 보낼 수 있다.
            - 결과는 요청 순서가 아니라 운송장 번호 순이다. 운송장 번호로 맞춰 본다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "처리 완료. 성공한 택배는 `arrived`, 실패한 운송장은 `failed`에 담긴다."),
        ApiResponse(
            responseCode = "400",
            description = "`invoiceNumbers`가 비어 있거나 50개를 넘음 (`ErrorResponse`) / `invoiceNumbers`가 없거나 JSON 형식이 잘못됨 (`DefaultErrorResponse`, 사유 문구 없음)",
            content = [
                Content(
                    schema = Schema(oneOf = [ErrorResponse::class, DefaultErrorResponse::class]),
                    examples = [ExampleObject(name = "50개 초과", value = """{"message": "한 번에 최대 50개까지 도착 처리할 수 있습니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PatchMapping("/complete/bulk")
    fun completeParcelScans(
        @Valid @RequestBody request: ParcelBulkCompleteRequest,
    ): ResponseEntity<ParcelBulkCompleteResponse> {
        val response = parcelService.completeParcelScans(request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "구역별 보관 택배 조회 (학생생활안전부 관리자)",
        description = """
            보관 중인(ARRIVED) 택배를 보관 구역별로 묶어 조회한다.

            - `zone`을 생략하면 A~F 구역과 **구역 미배정(`zone: null`)** 그룹을 모두 반환한다. 택배가 없는 구역도 `count: 0`으로 포함된다.
            - `zone`을 지정하면 해당 구역 그룹 하나만 반환한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`zone`이 허용되지 않은 값",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping("/zone")
    fun getParcelsByZone(
        @Parameter(description = "조회할 보관 구역 (생략 시 전체 구역 + 미배정)", example = "A")
        @RequestParam(required = false)
        zone: Zone?,
    ): ResponseEntity<ParcelZoneGroupResponse> {
        val response = parcelService.getParcelsByZone(zone)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "방치 택배 TOP 3 조회",
        description = """
            도착하고 24시간이 지나도록 찾아가지 않은 택배를 오래된 순으로 최대 3건 조회한다. 로그인한 사용자면 누구나 호출할 수 있다.

            - 조건: ARRIVED(보관 중) 상태이고 `arrivedAt`이 지금으로부터 24시간 이전인 택배
            - 정렬: `arrivedAt` 오래된 순 (같으면 택배 ID 순)
            - 방치 시간은 서버가 계산한 `elapsedSeconds`로 표시한다. 기기 시계로 `arrivedAt`과 비교하지 않는다.
            - 구역이 배정되지 않은 택배는 `zone: null`로 준다.
            - 방치된 택배가 없으면 `ranks: []`를 준다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping("/unclaimed/ranking")
    fun getUnclaimedRanking(): ResponseEntity<ParcelUnclaimedRankingResponse> {
        val response = parcelService.getUnclaimedRanking()
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "구역별 보관 택배 수 조회",
        description = """
            보관 중인(ARRIVED) 택배를 구역별로 세어 개수만 반환한다. 로그인한 사용자면 누구나 호출할 수 있다.

            - 운송장 번호·주인 이름 같은 택배 정보는 포함하지 않는다.
            - A~F 구역을 항상 순서대로 포함하고, 택배가 없는 구역은 `count: 0`으로 준다.
            - 구역이 배정되지 않은 택배는 세지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping("/zone/summary")
    fun getZoneSummary(): ResponseEntity<ParcelZoneSummaryResponse> {
        val response = parcelService.getZoneSummary()
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "보관 구역 배정 (학생생활안전부 관리자)",
        description = """
            택배의 보관 구역을 배정하거나 다른 구역으로 옮긴다. 택배 상태와 관계없이 변경할 수 있다.

            - 택배가 ARRIVED 상태일 때만 택배 주인에게 `ZONE_ASSIGNED` 알림이 생성된다.
            - 이미 배정된 구역과 같은 구역을 보내면 200으로 응답하지만 알림은 다시 생성되지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "배정 성공"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 택배 ID",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "존재하지 않는 택배 ID입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @PatchMapping("/{parcelId}/zone")
    fun assignZone(
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
        @RequestBody request: ParcelZoneAssignRequest,
    ): ResponseEntity<ParcelZoneAssignResponse> {
        val response = parcelService.assignZone(parcelId, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배 별칭 수정",
        description = """
            내가 등록한 택배의 별칭을 바꾼다. 택배 상태와 관계없이 바꿀 수 있다.

            - 별칭만 바꿀 수 있다. 운송장 번호나 택배사를 잘못 입력했으면 택배를 삭제(`DELETE /parcel/{parcelId}`)하고 다시 등록한다.
            - 앞뒤 공백은 지우고 저장한다.
            - 알림은 생성되지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "수정 성공. 변경된 택배 정보를 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "`alias`가 비어 있거나 255자를 넘음 (`ErrorResponse`) / `alias`가 없거나 null이거나 JSON 형식이 잘못됨 (`DefaultErrorResponse`, 사유 문구 없음)",
            content = [
                Content(
                    schema = Schema(oneOf = [ErrorResponse::class, DefaultErrorResponse::class]),
                    examples = [ExampleObject(name = "빈 별칭", value = """{"message": "별칭을 입력해 주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "본인이 등록한 택배가 아님 / 키오스크 계정(ADMIN + adminType KIOSK)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 택배 ID",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "존재하지 않는 택배 ID입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @PatchMapping("/{parcelId}")
    fun updateAlias(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
        @Valid @RequestBody request: ParcelAliasUpdateRequest,
    ): ResponseEntity<ParcelResponse> {
        val response = parcelEditService.updateAlias(user, parcelId, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "택배 삭제",
        description = """
            잘못 등록한 택배를 삭제한다. 삭제하면 같은 운송장 번호를 누구든 다시 등록할 수 있다.

            - 본인이 등록한 택배만 삭제할 수 있다.
            - 도착 전(PENDING)인 택배와, 택배사 배송 완료로만 도착 처리되고 키오스크에서 아직 스캔하지 않은 택배(ARRIVED, 구역 미배정)를 삭제할 수 있다.
              배송 완료로 조회되는 운송장(예: 집으로 배송된 택배)을 잘못 등록한 경우가 여기에 해당한다.
            - 키오스크·관리자 스캔으로 도착한 택배, 구역이 배정된 도착(ARRIVED) 택배, 수령한 택배는 409이다. 도착 전(PENDING) 택배는 구역이 있어도 삭제할 수 있다.
            - 분실 신고가 접수된 택배는 삭제할 수 없다(409).
            - 이 택배에 대한 알림(등록·도착 알림, 미수령 재알림, 대리 수령인 지정 알림 등)도 함께 삭제된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "삭제 성공"),
        ApiResponse(
            responseCode = "403",
            description = "본인이 등록한 택배가 아님 / 키오스크 계정(ADMIN + adminType KIOSK)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 택배 ID",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "존재하지 않는 택배 ID입니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "스캔·구역 배정으로 보관 중이거나 수령한 택배 / 분실 신고가 접수된 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(
                            name = "스캔 후",
                            value = """{"message": "도착 대기 중이거나 키오스크에서 아직 스캔하지 않은 택배만 삭제할 수 있습니다. (현재 상태: ARRIVED)"}""",
                        ),
                        ExampleObject(name = "분실 신고 있음", value = """{"message": "분실 신고가 접수된 택배는 삭제할 수 없습니다."}"""),
                    ],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @DeleteMapping("/{parcelId}")
    fun deleteParcel(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
    ): ResponseEntity<Void> {
        parcelEditService.deleteParcel(user, parcelId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "택배 수령 처리",
        description = """
            택배 주인이 보관함에서 택배를 가져갔음을 처리한다. 상태가 CLAIMED(수령 완료)로 바뀌고 수령 시각이 기록된다.

            - 앱이 핸드폰 카메라로 운송장 바코드를 읽고, 읽은 값을 `invoiceNumber`로 보낸다. 서버는 이미지를 받지 않는다.
            - 공백과 하이픈(대시 문자 포함)은 지우고 비교한다. `1234-5678-9012`와 `123456789012`는 같은 택배다.
            - 본인이 등록한 택배만 처리할 수 있다.
            - ARRIVED 상태의 택배만 처리할 수 있다.
            - 처리하면 본인에게 `CLAIMED` 알림이 생성된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "수령 처리 성공"),
        ApiResponse(
            responseCode = "400",
            description = "`invoiceNumber`가 비어 있음 (공백·하이픈뿐인 경우 포함)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "운송장 번호를 입력해 주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "본인의 택배가 아님",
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
            description = "ARRIVED 상태가 아님 (아직 도착 전이거나 이미 수령함)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "도착 완료(ARRIVED) 상태의 택배만 수령 처리할 수 있습니다. (현재 상태: CLAIMED)"}""")],
                ),
            ],
        ),
    )
    @PatchMapping("/claim")
    fun claimParcel(
        @AuthenticationPrincipal user: User,
        @RequestBody request: ParcelClaimRequest,
    ): ResponseEntity<ParcelClaimResponse> {
        val response = parcelService.claimParcel(user, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "키오스크 바코드 스캔 (키오스크·학생생활안전부 관리자)",
        description = """
            택배함 키오스크에서 운송장 바코드를 스캔하면, 서버가 택배 상태를 보고 도착 또는 수령 처리를 한다. 무엇을 했는지는 `action`으로 알려 준다.

            - PENDING이면 도착 처리한다. `action`은 `ARRIVED`이고, `zone`을 보냈으면 보관 구역도 배정하며, 택배 주인에게 `ARRIVED` 알림이 생성된다.
            - 택배사 배송 완료로 자동 도착 처리된 뒤 아직 스캔하지 않은 택배도 `claimerQrToken` 없이 보내면 `action`이 `ARRIVED`다. 도착 알림은 이미 보냈으므로, 구역이 바뀌었을 때만 `ZONE_ASSIGNED` 알림이 생성된다.
            - 스캔까지 끝난 ARRIVED인데 `claimerQrToken`이 없으면 아무것도 바꾸지 않고 `action: CLAIMER_REQUIRED`를 준다. 키오스크는 가져갈 사람의 수령 QR을 읽어 같은 `invoiceNumber`와 함께 다시 보낸다.
            - ARRIVED이고 `claimerQrToken`이 있으면 수령 처리한다. `action`은 `CLAIMED`이고, `parcel.claimedByName`이 가져간 사람이다. `zone`은 무시한다.
            - 주인과 주인이 지정한 대리 수령인(`PATCH /parcel/{parcelId}/delegate`)의 QR만 받는다. 대리 수령이면 주인에게 가는 `CLAIMED` 알림에 가져간 사람의 이름을 넣는다.
            - 수령 처리에 쓴 QR은 바로 폐기된다. 다음 택배를 수령하려면 새 QR이 필요하다. 400·403·409로 실패하면 폐기되지 않는다.
            - 이미 CLAIMED이면 409이다.
            - 운송장 번호의 공백과 하이픈(대시 문자 포함)은 지우고 비교한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "도착 처리함 / 수령자 QR이 필요함 / 수령 처리함. `action`으로 구분한다."),
        ApiResponse(
            responseCode = "400",
            description = "운송장 번호가 비어 있음 (공백·하이픈뿐인 경우 포함. 권한 확인 뒤에 검사하므로 권한이 없으면 403이 먼저 난다) / 수령 QR이 만료됐거나 유효하지 않음 (재발급이나 수령으로 폐기된 QR 포함)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "빈 운송장 번호", value = """{"message": "운송장 번호를 입력해 주세요."}"""),
                        ExampleObject(name = "유효하지 않은 수령 QR", value = """{"message": "만료되었거나 유효하지 않은 수령 QR입니다. 앱에서 새 QR을 보여 주세요."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "호출한 계정이 키오스크(ADMIN + adminType KIOSK)나 학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님 (`DefaultErrorResponse`, 사유 문구 없음) / QR 주인이 이 택배를 가져갈 수 없는 사람임 (`ErrorResponse`)",
            content = [
                Content(
                    schema = Schema(oneOf = [ErrorResponse::class, DefaultErrorResponse::class]),
                    examples = [
                        ExampleObject(name = "가져갈 수 없는 사람", value = """{"message": "택배 주인이나 주인이 지정한 대리 수령인만 가져갈 수 있습니다."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "해당 운송장 번호로 등록된 택배가 없음. 괄호 안에는 공백·하이픈을 지우기 전, 보낸 값 그대로를 보여 준다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 운송장 번호의 택배를 찾을 수 없습니다. (1234-5678-9012)"}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "이미 수령 완료(CLAIMED)된 택배 / 도착 처리 전(PENDING)인 택배에 `claimerQrToken`을 보냄",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "이미 수령함", value = """{"message": "이미 수령 완료된 택배입니다."}"""),
                        ExampleObject(name = "도착 처리 전", value = """{"message": "아직 도착 처리되지 않은 택배입니다. 도착 처리한 뒤 수령해 주세요."}"""),
                    ],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyAuthority('ADMIN_KIOSK', 'ADMIN_STAFF')")
    @PatchMapping("/kiosk/scan")
    fun scanAtKiosk(
        @RequestBody request: ParcelKioskScanRequest,
    ): ResponseEntity<ParcelKioskScanResponse> {
        val response = parcelService.scanAtKiosk(request)
        return ResponseEntity.ok(response)
    }
}
