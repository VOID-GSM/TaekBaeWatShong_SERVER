package com.example.taekbaewatshongserver.domain.notification.controller

import com.example.taekbaewatshongserver.domain.notification.dto.request.DeviceTokenDeleteRequest
import com.example.taekbaewatshongserver.domain.notification.dto.request.DeviceTokenRegisterRequest
import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationDeleteRequest
import com.example.taekbaewatshongserver.domain.notification.dto.request.NotificationSettingUpdateRequest
import com.example.taekbaewatshongserver.domain.notification.dto.response.DeviceTokenResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationDeleteResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationListResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationReadAllResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationReadResponse
import com.example.taekbaewatshongserver.domain.notification.dto.response.NotificationSettingResponse
import com.example.taekbaewatshongserver.domain.notification.service.DeviceTokenService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationService
import com.example.taekbaewatshongserver.domain.notification.service.NotificationSettingService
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
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*

@Tag(name = ApiTags.NOTIFICATION)
@RestController
@RequestMapping("/notification")
class NotificationController(
    private val notificationService: NotificationService,
    private val deviceTokenService: DeviceTokenService,
    private val notificationSettingService: NotificationSettingService,
) {

    @Operation(
        summary = "내 알림 목록 조회",
        description = """
            로그인한 사용자의 알림을 최신순으로 조회한다. 커서 기반 페이지네이션을 쓴다.

            - 첫 페이지는 `cursor` 없이 요청하고, 다음 페이지는 응답의 `nextCursor` 값을 `cursor`로 보낸다.
            - `nextCursor`가 `null`이면 마지막 페이지다.
            - `unreadCount`는 페이지와 관계없이 안 읽은 알림 전체 개수다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping
    fun getNotifications(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "이전 페이지 응답의 `nextCursor` (첫 페이지는 생략). 이 ID보다 오래된 알림을 조회한다.", example = "120")
        @RequestParam(required = false)
        cursor: Long?,
        @Parameter(description = "페이지 크기 (1~100, 기본 20). 범위를 벗어나면 가까운 값으로 맞춰진다.", example = "20")
        @RequestParam(required = false)
        size: Int?,
    ): ResponseEntity<NotificationListResponse> {
        val response = notificationService.getNotifications(user, cursor, size)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "알림 읽음 처리",
        description = """
            알림 한 건을 읽음 처리한다. 이미 읽은 알림이어도 성공으로 응답한다.

            - 본인의 알림만 처리할 수 있다.
            - 응답의 `unreadCount`로 배지 숫자를 바로 갱신할 수 있다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "읽음 처리 성공"),
        ApiResponse(
            responseCode = "403",
            description = "본인의 알림이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않는 알림",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 알림을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @PatchMapping("/{notificationId}/read")
    fun markAsRead(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "알림 ID", example = "1")
        @PathVariable
        notificationId: Long,
    ): ResponseEntity<NotificationReadResponse> {
        val response = notificationService.markAsRead(user, notificationId)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "알림 모두 읽음 처리",
        description = """
            로그인한 사용자가 받은 안 읽은 알림을 한 번에 모두 읽음 처리한다.

            - 안 읽은 알림이 없어도 200으로 같은 형태를 돌려준다(`updatedCount: 0`).
            - 지운 알림은 건드리지 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "처리 성공"),
    )
    @PatchMapping("/read-all")
    fun markAllAsRead(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<NotificationReadAllResponse> {
        val response = notificationService.markAllAsRead(user)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "알림 한 건 삭제",
        description = """
            알림 한 건을 지운다. 지운 알림은 목록과 `unreadCount`에서 빠진다.

            - 본인의 알림만 지울 수 있다.
            - 이미 지운 알림은 없는 알림과 같게 404다. 지운 알림의 푸시를 눌러 읽음 처리(`PATCH /notification/{notificationId}/read`)해도 404다.
            - 지워도 같은 택배의 방치 재알림·대리 수령인 지정 알림이 다시 가지는 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "삭제 성공"),
        ApiResponse(
            responseCode = "403",
            description = "본인의 알림이 아님",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
        ApiResponse(
            responseCode = "404",
            description = "존재하지 않거나 이미 지운 알림",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "해당 알림을 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @DeleteMapping("/{notificationId}")
    fun deleteNotification(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "알림 ID", example = "1")
        @PathVariable
        notificationId: Long,
    ): ResponseEntity<Void> {
        notificationService.delete(user, notificationId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "알림 여러 건·전체 삭제",
        description = """
            로그인한 사용자가 받은 알림을 지운다.

            - 본문 없이(또는 `notificationIds` 없이) 보내면 받은 알림을 **모두** 지운다.
            - `notificationIds`를 보내면 그 알림만 지운다(1~100개). 본인 알림이 아니거나 이미 지운 ID는 오류 없이 건너뛰고, `deletedCount`에 들어가지 않는다.
            - 지워도 같은 택배의 방치 재알림·대리 수령인 지정 알림이 다시 가지는 않는다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "삭제 성공 (지운 알림이 없어도 200)"),
        ApiResponse(
            responseCode = "400",
            description = "`notificationIds`가 비었거나 100개를 넘음, 또는 요청 본문을 JSON으로 읽을 수 없음",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "지울 알림은 1개 이상 100개 이하로 선택해 주세요."}""")],
                ),
            ],
        ),
    )
    @DeleteMapping
    fun deleteNotifications(
        @AuthenticationPrincipal user: User,
        @RequestBody(required = false) @Valid request: NotificationDeleteRequest?,
    ): ResponseEntity<NotificationDeleteResponse> {
        val response = notificationService.deleteAll(user, request?.notificationIds)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "디바이스 토큰 등록",
        description = """
            푸시 알림을 받을 기기의 Expo 푸시 토큰을 등록한다. 앱 실행·로그인 시마다 호출해도 된다.

            - 이미 등록된 토큰이면 새로 만들지 않고, 소유자를 현재 사용자로·플랫폼을 요청 값으로 바꾼다. (기기에서 계정을 바꿔 로그인한 경우)
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "등록 성공 (기존 토큰을 갱신한 경우에도 201)"),
        ApiResponse(
            responseCode = "400",
            description = "`deviceToken`이 255자를 넘거나 Expo 푸시 토큰(`ExponentPushToken[...]`) 형식이 아니거나, `platform`이 ANDROID / IOS / WEB 중 하나가 아님. 요청 본문을 JSON으로 읽을 수 없을 때도 같은 형식으로 응답한다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "토큰 형식 오류", value = """{"message": "Expo 푸시 토큰 형식이 아닙니다. (ExponentPushToken[...])"}"""),
                        ExampleObject(name = "플랫폼 오류", value = """{"message": "유효하지 않은 플랫폼입니다. (WINDOWS)"}"""),
                    ],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "409",
            description = "같은 토큰이 동시에 등록되는 중. 잠시 후 다시 요청하면 된다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 등록 처리 중인 디바이스 토큰입니다. 다시 시도해주세요."}""")],
                ),
            ],
        ),
    )
    @PostMapping("/token")
    fun registerDeviceToken(
        @AuthenticationPrincipal user: User,
        @RequestBody @Valid request: DeviceTokenRegisterRequest,
    ): ResponseEntity<DeviceTokenResponse> {
        val response = deviceTokenService.registerDeviceToken(user, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @Operation(
        summary = "디바이스 토큰 삭제",
        description = """
            로그아웃할 때 이 기기의 푸시 토큰을 현재 사용자에게서 해제한다. 해제한 뒤에는 이 기기로 이전 계정의 알림이 가지 않는다.

            - 로그인한 사용자 본인 소유의 토큰만 삭제한다.
            - 등록되지 않은 토큰이거나 이미 다른 사용자에게 넘어간 토큰이면 아무것도 지우지 않고 똑같이 204로 응답한다. (로그아웃을 막지 않도록)
            - 액세스 토큰을 지우기 **전에** 호출해야 한다.
            - 이 API만 **만료된 액세스 토큰도 받는다** (서명이 맞을 때). 액세스 토큰이 만료된 상태(예: refresh token까지 만료되어 다시 로그인해야 하는 경우)에서 로그아웃해도 토큰을 지울 수 있게 하기 위해서다. 앱은 만료 여부와 관계없이 저장된 액세스 토큰을 그대로 실어 보내면 된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "삭제 성공 (지울 토큰이 없어도 204)"),
        ApiResponse(responseCode = "401", description = "액세스 토큰이 없거나, 서명이 맞지 않거나, 형식이 틀림 (만료만 된 토큰은 받는다)"),
    )
    @DeleteMapping("/token")
    fun deleteDeviceToken(
        @AuthenticationPrincipal user: User,
        @RequestBody request: DeviceTokenDeleteRequest,
    ): ResponseEntity<Void> {
        deviceTokenService.deleteDeviceToken(user, request)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "내 알림 수신 설정 조회",
        description = """
            로그인한 사용자의 푸시 알림 수신 여부를 조회한다. 설정은 기기가 아니라 계정에 저장된다.

            - 한 번도 바꾼 적이 없으면 `pushEnabled`는 `true`다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping("/settings")
    fun getSetting(
        @AuthenticationPrincipal user: User,
    ): ResponseEntity<NotificationSettingResponse> {
        val response = notificationSettingService.getSetting(user)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "내 알림 수신 설정 변경",
        description = """
            로그인한 사용자의 푸시 알림 수신 여부를 바꾼다.

            - `pushEnabled`가 `false`이면 이 계정의 모든 기기로 푸시를 보내지 않는다. 알림 목록에는 계속 저장된다.
            - 디바이스 토큰은 그대로 두면 된다. 다시 켜면 바로 푸시가 간다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "변경 성공. 바뀐 설정을 돌려준다."),
        ApiResponse(
            responseCode = "400",
            description = "`pushEnabled`가 없거나 null이거나, 요청 본문이 없거나 JSON으로 읽을 수 없음 (`{\"pushEnabled\": \"abc\"}` 등)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [
                        ExampleObject(name = "값 누락", value = """{"message": "pushEnabled 값을 true 또는 false로 보내주세요."}"""),
                        ExampleObject(name = "본문 오류", value = """{"message": "요청 본문을 읽을 수 없습니다. JSON 형식과 값의 타입을 확인해주세요."}"""),
                    ],
                ),
            ],
        ),
    )
    @PatchMapping("/settings")
    fun updateSetting(
        @AuthenticationPrincipal user: User,
        @RequestBody request: NotificationSettingUpdateRequest,
    ): ResponseEntity<NotificationSettingResponse> {
        val response = notificationSettingService.updateSetting(user, request)
        return ResponseEntity.ok(response)
    }

    // 이 컨트롤러의 API는 400을 {message} 형식으로 명세하므로 본문 파싱 실패도 같은 형식으로 맞춘다.
    // 다른 API까지 바꾸면 각 API의 400 명세(DefaultErrorResponse)도 고쳐야 해서 범위를 이 컨트롤러로 한정한다.
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleHttpMessageNotReadableException(e: HttpMessageNotReadableException): ResponseEntity<ErrorResponse> = ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(ErrorResponse(message = "요청 본문을 읽을 수 없습니다. JSON 형식과 값의 타입을 확인해주세요."))
}
