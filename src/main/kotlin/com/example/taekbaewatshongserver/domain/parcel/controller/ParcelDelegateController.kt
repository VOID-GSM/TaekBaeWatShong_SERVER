package com.example.taekbaewatshongserver.domain.parcel.controller

import com.example.taekbaewatshongserver.domain.parcel.dto.request.ParcelDelegateRequest
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelDelegateCandidateListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelDelegateService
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
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// 키오스크 계정은 ROLE_* 권한이 없으므로 아래 게이트에서 막힌다.
@Tag(name = ApiTags.PARCEL)
@RestController
@RequestMapping("/parcel")
class ParcelDelegateController(
    private val parcelDelegateService: ParcelDelegateService,
) {

    @Operation(
        summary = "대리 수령인 검색",
        description = """
            택배를 대신 가져갈 사람을 찾는다. 탈퇴하지 않은 학생·선생님 중 본인을 뺀 사람이 나온다.

            - `keyword`는 앞뒤 공백을 빼고 두 글자 이상이어야 한다.
            - 이름은 일부만 일치해도 찾고, 학번은 전체가 일치해야 찾는다.
            - 학번은 응답에 담지 않고 학년·반만 내려 준다. 같은 반에 이름이 같은 사람이 있으면 학번 전체로 검색해 구분한다.
            - 채팅에서 나를 차단했거나 내가 차단한 사람은 나오지 않는다.
            - 이름순으로 최대 20명이다. 원하는 사람이 없으면 검색어를 더 길게 입력한다.
            - 학생·선생님과 학생생활안전부 관리자(ADMIN + adminType STAFF)만 검색할 수 있다. 택배기사 관리자(DRIVER)·유형이 정해지지 않은 관리자·키오스크 계정은 403이다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "검색 성공 (없으면 빈 목록)"),
        ApiResponse(
            responseCode = "400",
            description = "검색어가 두 글자 미만 (`keyword`를 아예 보내지 않으면 `DefaultErrorResponse`)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "검색어를 두 글자 이상 입력해 주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "403",
            description = "학생·선생님·학생생활안전부 관리자가 아님 (택배기사 관리자, 유형이 정해지지 않은 관리자, 키오스크 계정)",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER') or hasAuthority('ADMIN_STAFF')")
    @GetMapping("/delegate/candidates")
    fun searchCandidates(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "이름 일부 또는 학번 전체 (두 글자 이상)", example = "철수")
        @RequestParam
        keyword: String,
    ): ResponseEntity<ParcelDelegateCandidateListResponse> {
        val response = parcelDelegateService.searchCandidates(user, keyword)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "부탁받은 택배 조회",
        description = """
            다른 사람이 나를 대리 수령인으로 지정한 택배를 등록 최신순으로 조회한다.

            - PENDING·ARRIVED 택배만 나온다. 수령이 끝났거나 주인이 지정을 바꾸거나 해제하면 목록에서 빠진다.
            - 주인은 `ownerName`, 보관 위치는 `zone`으로 확인한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공 (없으면 빈 목록)"),
        ApiResponse(
            responseCode = "403",
            description = "키오스크 계정은 조회할 수 없음",
            content = [Content(schema = Schema(implementation = DefaultErrorResponse::class))],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @GetMapping("/delegated")
    fun getDelegatedParcels(@AuthenticationPrincipal user: User): ResponseEntity<ParcelListResponse> {
        val response = parcelDelegateService.getDelegatedParcels(user)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "대리 수령인 지정",
        description = """
            내 택배 하나를 대신 가져갈 사람을 지정한다. 지정된 사람은 키오스크에서 자기 수령 QR로 그 택배를 가져갈 수 있다.

            - 택배마다 한 명이다. 다른 사람을 지정하면 이전 사람은 가져갈 수 없게 된다. 주인은 언제나 가져갈 수 있다.
            - PENDING·ARRIVED 택배에 지정할 수 있다.
            - 지정된 사람에게 `DELEGATED` 알림이 생성된다. 같은 택배로는 한 사람에게 한 번만 생성되므로, 해제했다가 다시 지정해도 또 가지 않는다.
            - 대신 수령하면 주인에게 `CLAIMED` 알림이 간다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "지정 성공. `delegateName`에 지정한 사람의 이름이 담긴다."),
        ApiResponse(
            responseCode = "400",
            description = "지정할 수 없는 사용자 (본인, 없는 사용자, 탈퇴한 사용자, 관리자, 채팅에서 서로 한쪽이라도 차단한 사용자)",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "대리 수령인으로 지정할 수 없는 사용자입니다."}""")],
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
            description = "이미 수령 완료(CLAIMED)된 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 수령 완료된 택배입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @PatchMapping("/{parcelId}/delegate")
    fun assign(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
        @RequestBody request: ParcelDelegateRequest,
    ): ResponseEntity<ParcelResponse> {
        val response = parcelDelegateService.assign(user, parcelId, request)
        return ResponseEntity.ok(response)
    }

    @Operation(
        summary = "대리 수령인 해제",
        description = "내 택배의 대리 수령인 지정을 해제한다. 지정된 사람이 없어도 204이다.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "해제 성공"),
        ApiResponse(
            responseCode = "403",
            description = "본인의 택배가 아님",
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
            description = "이미 수령 완료(CLAIMED)된 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 수령 완료된 택배입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @DeleteMapping("/{parcelId}/delegate")
    fun revoke(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
    ): ResponseEntity<Void> {
        parcelDelegateService.revoke(user, parcelId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "대리 수령 거절",
        description = """
            나를 대리 수령인으로 지정한 택배에서 스스로 빠진다. 부탁받은 택배 목록에서도 사라진다.

            - 주인에게 알림은 가지 않고, 주인이 보는 택배의 `delegateName`이 null이 된다.
            - 주인이 다시 지정할 수는 있지만 `DELEGATED` 알림은 또 가지 않는다. 지정 자체를 막으려면 채팅에서 상대를 차단한다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "거절 성공"),
        ApiResponse(
            responseCode = "403",
            description = "이 택배의 대리 수령인이 아님 (이미 거절했거나 주인이 바꾼 경우 포함)",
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
            description = "이미 수령 완료(CLAIMED)된 택배",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "이미 수령 완료된 택배입니다."}""")],
                ),
            ],
        ),
    )
    @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER', 'ADMIN')")
    @DeleteMapping("/{parcelId}/delegate/me")
    fun decline(
        @AuthenticationPrincipal user: User,
        @Parameter(description = "택배 ID", example = "1")
        @PathVariable
        parcelId: Long,
    ): ResponseEntity<Void> {
        parcelDelegateService.decline(user, parcelId)
        return ResponseEntity.noContent().build()
    }
}
