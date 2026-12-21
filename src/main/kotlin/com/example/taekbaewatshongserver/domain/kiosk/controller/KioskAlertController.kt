package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertListResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskAlertService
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
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@Tag(name = ApiTags.KIOSK)
@RestController
@RequestMapping("/parcel/kiosk/alerts")
class KioskAlertController(
    private val kioskAlertService: KioskAlertService,
) {

    @Operation(
        summary = "미스캔 의심 기록 업로드 (키오스크·학생생활안전부 관리자)",
        description = """
            키오스크가 택배를 스캔하지 않고 가져간 것으로 의심되는 순간의 사진과 촬영 시각을 올린다. `multipart/form-data`로 보낸다.

            - `image`: JPEG 사진 파일. 파일 앞부분이 JPEG 형식(`FF D8 FF`)인지로 판별하며, 파트의 Content-Type은 보지 않는다.
            - 사진 크기는 **2MB 이하**여야 한다. 넘으면 413이며, 이 413은 권한 검사보다 먼저 난다.
            - `occurredAt`: 촬영 시각. `yyyy-MM-ddTHH:mm:ss` 형식이고 오프셋(`+09:00`, `Z`) 없이 서버 시간(KST) 기준으로 보낸다. 초는 생략할 수 있다.
            - `occurredAt`이 서버 시각보다 5분 넘게 미래이거나 7일보다 오래됐으면 400이다.
            - 기록과 사진은 촬영 후 7일이 지나면 삭제된다.
            - `eventId`(선택): 키오스크가 사건마다 만든 ID(예: UUID), 64자 이하. 응답을 못 받고 같은 `eventId`로 다시 보내면 새로 저장하지 않고 처음 저장한 기록의 ID를 200으로 돌려준다. 보내지 않으면 보낼 때마다 기록이 하나씩 생긴다.
            - 두 값이 모두 틀리면 사진 쪽 오류가 먼저 반환된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "저장 성공. 기록 ID를 반환한다."),
        ApiResponse(responseCode = "200", description = "같은 `eventId`로 이미 저장된 기록이 있음. 새로 저장하지 않고 그 기록 ID를 반환한다."),
        ApiResponse(
            responseCode = "400",
            description = "사진이 없거나 JPEG가 아님, 촬영 시각이 없거나 형식·범위가 잘못됨, 또는 사건 ID가 64자를 넘음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "사진 없음", value = """{"message": "사진 파일(image)을 첨부해 주세요."}"""),
                        ExampleObject(name = "JPEG 아님", value = """{"message": "JPEG 형식의 사진만 올릴 수 있습니다."}"""),
                        ExampleObject(name = "촬영 시각 없음", value = """{"message": "촬영 시각(occurredAt)을 입력해 주세요."}"""),
                        ExampleObject(
                            name = "촬영 시각 형식 오류",
                            value = """{"message": "촬영 시각(occurredAt) 형식이 올바르지 않습니다. 예: 2026-12-16T14:30:00"}""",
                        ),
                        ExampleObject(name = "미래 시각", value = """{"message": "촬영 시각(occurredAt)이 서버 시각보다 미래입니다."}"""),
                        ExampleObject(
                            name = "보관 기간 초과",
                            value = """{"message": "촬영 시각(occurredAt)이 보관 기간(7일)보다 오래되었습니다."}""",
                        ),
                        ExampleObject(name = "사건 ID 길이 초과", value = """{"message": "사건 ID(eventId)는 64자 이하여야 합니다."}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "키오스크(ADMIN + adminType KIOSK)나 학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "413",
            description = "사진이 2MB를 넘음 (요청 전체가 3MB를 넘는 경우 포함)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "파일 크기는 2MB 이하여야 합니다."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "415",
            description = "요청이 `multipart/form-data`가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    // 키오스크 계정은 올리기만 한다. 사람이 찍힌 사진이라 조회는 학생생활안전부 관리자만 할 수 있다.
    @PreAuthorize("hasAnyAuthority('ADMIN_KIOSK', 'ADMIN_STAFF')")
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun createAlert(
        @Parameter(description = "JPEG 사진 파일 (2MB 이하)")
        @RequestPart(name = "image", required = false)
        image: MultipartFile?,
        @Parameter(description = "촬영 시각 (서버 시간 기준, 오프셋 없음)", example = "2026-12-16T14:30:00")
        @RequestParam(name = "occurredAt", required = false)
        occurredAt: String?,
        @Parameter(description = "키오스크가 사건마다 만든 ID (선택, 64자 이하). 재전송을 같은 기록으로 묶는다.", example = "3f2b8c1e-7a4d-4e1b-9c2a-5d6e7f809a1b")
        @RequestParam(name = "eventId", required = false)
        eventId: String?,
    ): ResponseEntity<KioskAlertCreateResponse> {
        val result = kioskAlertService.createAlert(image, occurredAt, eventId)
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(result.alert)
    }

    @Operation(
        summary = "미스캔 의심 기록 목록 조회 (학생생활안전부 관리자)",
        description = """
            최근 7일 안에 촬영된 미스캔 의심 기록을 촬영 시각 최신순(같으면 ID 큰 순)으로 조회한다.

            - 사진은 목록에 담기지 않는다. 각 기록의 `id`로 `GET /parcel/kiosk/alerts/{id}/image`를 호출해 받는다.
            - 기록이 없으면 `alerts: []`를 준다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    @GetMapping
    fun getAlerts(): ResponseEntity<KioskAlertListResponse> {
        val response = kioskAlertService.getAlerts()
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "미스캔 의심 기록 사진 조회 (학생생활안전부 관리자)",
        description = """
            기록 한 건의 사진을 JPEG 바이트 그대로 반환한다. (`Content-Type: image/jpeg`)

            - 토큰이 필요하므로 `<img src>`에 주소를 바로 넣을 수 없다. `Authorization` 헤더를 붙여 받은 뒤 blob URL로 표시한다.
            - 응답은 브라우저·프록시에 캐시되지 않는다(`Cache-Control: no-store, private`).
            - 촬영 후 7일이 지난 기록은 아직 삭제 전이어도 404다.
        """,
    )
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "조회 성공. 본문은 JPEG 바이트",
            content = [Content(mediaType = MediaType.IMAGE_JPEG_VALUE, schema = Schema(type = "string", format = "binary"))],
        ),
        ApiResponse(
            responseCode = "400",
            description = "`alertId`가 숫자가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생생활안전부 관리자(ADMIN + adminType STAFF)가 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않거나 보관 기간(7일)이 지난 기록",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "존재하지 않거나 보관 기간이 지난 기록입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAuthority('ADMIN_STAFF')")
    // produces를 지정하면 404 오류 본문(JSON)을 쓸 수 없게 되므로 지정하지 않고 응답에서 Content-Type을 정한다.
    @GetMapping("/{alertId}/image")
    fun getAlertImage(
        @Parameter(description = "기록 ID", example = "1")
        @PathVariable
        alertId: Long,
    ): ResponseEntity<ByteArray> {
        val image = kioskAlertService.getAlertImage(alertId)
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .cacheControl(CacheControl.noStore().cachePrivate())
            .body(image)
    }
}
