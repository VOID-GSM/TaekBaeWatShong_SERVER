package com.example.taekbaewatshongserver.domain.user.controller

import com.example.taekbaewatshongserver.domain.user.dto.UserResponse
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.example.taekbaewatshongserver.domain.user.service.UserService
import com.example.taekbaewatshongserver.domain.user.service.UserWithdrawalService
import com.example.taekbaewatshongserver.global.config.ApiTags
import com.example.taekbaewatshongserver.global.exception.ErrorResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = ApiTags.USER)
@RestController
@RequestMapping("/api/users")
class UserController(
    private val userService: UserService,
    private val userWithdrawalService: UserWithdrawalService,
) {

    @Operation(
        summary = "내 정보 조회",
        description = "토큰의 사용자 정보를 조회한다. 로그인 직후 역할(`role`)을 확인해 화면을 나눌 때 쓴다. 관리자 앱은 `voidTeam`으로 VOID 팀 계정을 구분하고, `canIssueAdminInviteCode`일 때만 초대 코드 메뉴를 보여 준다.",
    )
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "조회 성공"),
    )
    @GetMapping("/me")
    fun me(@AuthenticationPrincipal user: User): UserResponse = userService.getMe(user)

    @Operation(
        summary = "회원 탈퇴",
        description = """
            로그인한 사용자 본인의 계정을 탈퇴 처리한다. 되돌릴 수 없다.

            - 내 택배, 수령 QR, 받은 알림, 알림 설정, 디바이스 토큰, refresh token, 분실 신고를 지운다.
            - 채팅방과 메시지는 상대를 위해 남기고, 상대에게는 내가 "탈퇴한 사용자"로 보인다(`partner.withdrawn = true`). 이후 그 방에는 메시지를 보낼 수 없다.
            - 상대가 이미 탈퇴한 채팅방은 남길 상대가 없으므로 메시지와 함께 지운다.
            - 계정의 이름·이메일·학번·소셜 계정 식별자는 지우고, 대리 수령·택배기사 QR 스캔·초대 코드 기록은 "탈퇴한 사용자"로 익명화해 남긴다.
            - 성공한 뒤에는 이 계정의 액세스 토큰과 refresh token이 모두 401이 된다. 앱은 저장된 토큰을 지우고 로그인 화면으로 보내면 된다.
            - 같은 Google·DataGSM 계정으로 다시 로그인하면 새 계정으로 가입된다.
        """,
    )
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "탈퇴 완료"),
        ApiResponse(
            responseCode = "409",
            description = "탈퇴할 수 없는 상태. 도착했지만 찾아가지 않은 택배가 있거나, 마지막 관리자이거나, 초대 코드를 발급하는 첫 관리자 계정이다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "도착했지만 아직 찾아가지 않은 택배가 있습니다. 택배를 수령한 뒤 탈퇴해주세요."}""")],
                ),
            ],
        ),
        ApiResponse(
            responseCode = "404",
            description = "이미 탈퇴 처리된 계정. 탈퇴 요청이 동시에 두 번 들어오면 늦게 처리된 쪽이 받는다.",
            content = [
                Content(
                    schema = Schema(implementation = ErrorResponse::class),
                    examples = [ExampleObject(value = """{"message": "사용자를 찾을 수 없습니다."}""")],
                ),
            ],
        ),
    )
    @DeleteMapping("/me")
    fun withdraw(@AuthenticationPrincipal user: User): ResponseEntity<Void> {
        userWithdrawalService.withdraw(user)
        return ResponseEntity.noContent().build()
    }
}
