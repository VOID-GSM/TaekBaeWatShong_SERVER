package com.example.taekbaewatshongserver.global.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.servers.Server
import io.swagger.v3.oas.models.tags.Tag
import org.springdoc.core.customizers.GlobalOpenApiCustomizer
import org.springdoc.core.customizers.OperationCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun openAPI(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("택배왔숑 API")
                .version("v1")
                .description(API_DESCRIPTION),
        )
        // 프록시(HTTPS) 뒤에서도 Try it out이 현재 접속한 주소로 요청하도록 상대 경로를 쓴다.
        .servers(listOf(Server().url("/").description("현재 서버")))
        .components(
            Components().addSecuritySchemes(
                BEARER_AUTH,
                SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")
                    .description("로그인 API로 받은 `token` 값을 입력한다. (`Bearer ` 접두사는 자동으로 붙는다)"),
            ),
        )
        .addSecurityItem(SecurityRequirement().addList(BEARER_AUTH))
        .tags(
            listOf(
                Tag().name(ApiTags.OAUTH).description(
                    "Google·DataGSM 소셜 로그인 API. 브라우저 리다이렉트로 동작하므로 Swagger의 Try it out으로는 끝까지 진행할 수 없다.",
                ),
                Tag().name(ApiTags.EMAIL_AUTH).description("이메일·비밀번호 회원가입/로그인 API. 성공하면 바로 액세스 토큰(JWT)과 refresh token을 발급한다."),
                Tag().name(ApiTags.TOKEN).description(
                    "refresh token으로 액세스 토큰을 재발급하고, 로그아웃 시 refresh token을 폐기하는 API. 로그인 1회마다 refresh token 묶음(family)이 하나 생긴다.",
                ),
                Tag().name(ApiTags.USER).description("로그인한 사용자 본인 정보 조회·회원 탈퇴 API."),
                Tag().name(ApiTags.PARCEL).description(
                    "택배 등록·조회·도착 처리·구역 배정·수령 API. 상태는 PENDING(도착 예정) → ARRIVED(도착 완료) → CLAIMED(수령 완료) 순서로만 바뀐다.",
                ),
                Tag().name(ApiTags.REPORT).description("택배 분실 신고 API. 진행 상태는 RECEIVED(접수) / IN_PROGRESS(처리 중) / DONE(완료)."),
                Tag().name(ApiTags.NOTIFICATION).description(
                    "택배·분실 신고 알림 조회·읽음 처리, 푸시용 디바이스 토큰 등록, 계정별 푸시 수신 설정 API. 알림은 택배 상태나 분실 신고 처리 상태가 바뀔 때, 새 분실 신고가 접수될 때(학생생활안전부 관리자에게) 서버가 자동으로 만든다. 새 채팅 메시지는 알림 목록에 저장하지 않고 푸시만 보낸다(`type` CHAT_MESSAGE).",
                ),
                Tag().name(ApiTags.CHAT).description(
                    "1:1 채팅 API. 택배기사(ADMIN) ↔ 학생/선생님은 항상 가능하고, 학생 ↔ 선생님은 양쪽 모두 DataGSM 계정일 때만 가능하다.",
                ),
                Tag().name(ApiTags.CHATBOT).description(
                    "학생 전용 챗봇 상담 API. 택배·분실 신고 질문에 챗봇이 답하고, 필요하면 학생부(학생생활안전부), 학생회, VOID(서비스 문의) 담당자와의 1:1 채팅방으로 연결한다. 챗봇이 답하지 못해도 대체 답변으로 201을 준다.",
                ),
                Tag().name(ApiTags.DRIVER_QR).description("택배기사 QR 발급·스캔 API. 모두 관리자(ADMIN) 전용."),
                Tag().name(ApiTags.KIOSK).description(
                    "택배 보관 장소 키오스크의 미스캔 의심 기록(사진·촬영 시각) 업로드·조회 API. 업로드는 키오스크(ADMIN + adminType KIOSK)와 학생생활안전부 관리자(ADMIN + adminType STAFF)가, 조회는 학생생활안전부 관리자만 할 수 있다. 기록과 사진은 촬영 후 7일이 지나면 삭제된다.",
                ),
                Tag().name(ApiTags.ADMIN_INVITE).description("관리자 초대 코드 발급 API. 관리자(ADMIN) 전용이며, 첫 관리자 계정만 발급할 수 있다. 코드 하나를 발급할 때 정한 인원(기본 1명, 최대 20명)까지 쓸 수 있고, 24시간 뒤 만료된다."),
                Tag().name(ApiTags.ADMIN_ACCOUNT).description("학생생활안전부 관리자(ADMIN + adminType STAFF)의 이메일 가입(LOCAL) 계정 조회·비활성화 API. 이메일 가입은 이메일 소유를 확인하지 않으므로, 소셜 로그인과 충돌하는 LOCAL 계정을 정리할 때 쓴다."),
            ),
        )

    // 컨트롤러의 description을 여러 줄 문자열로 쓰면 들여쓰기가 마크다운 코드 블록으로 보이므로 제거한다.
    @Bean
    fun trimDescriptionCustomizer(): OperationCustomizer = OperationCustomizer { operation, _ ->
        operation.description = operation.description?.trimIndent()
        operation
    }

    // 로그인이 필요한 API는 토큰이 없거나 만료·위조면 JsonAuthenticationEntryPoint가 401을 주므로 모든 해당 API에 401을 명시한다.
    // 컨트롤러가 401을 따로 설명한 API(키오스크 세션 등)는 그 설명을 덮어쓰지 않는다.
    @Bean
    fun unauthorizedResponseCustomizer(): GlobalOpenApiCustomizer = GlobalOpenApiCustomizer { openApi ->
        openApi.paths.values
            .flatMap { it.readOperations() }
            .filter { it.security == null }
            .filter { it.responses["401"] == null }
            .forEach { operation ->
                operation.responses.addApiResponse(
                    "401",
                    ApiResponse()
                        .description("토큰이 없거나 만료·위조됨, 또는 탈퇴한 계정의 토큰. `POST /auth/refresh`로 재발급한 뒤 다시 요청한다.")
                        .content(
                            Content().addMediaType(
                                "application/json",
                                MediaType().schema(Schema<Any>().`$ref`("#/components/schemas/ErrorResponse")),
                            ),
                        ),
                )
            }
    }

    companion object {
        const val BEARER_AUTH = "bearerAuth"

        private val API_DESCRIPTION =
            """
            택배왔숑 서버 API 문서입니다.

            ## 인증
            1. 로그인 API(이메일 로그인 또는 OAuth 로그인 후 `GET /auth/token`)로 JWT(`token`)와 refresh token(`refreshToken`)을 받습니다.
            2. 오른쪽 위 **Authorize** 버튼에 받은 `token` 값을 넣으면 이후 요청에 `Authorization: Bearer {token}` 헤더가 붙습니다.
            3. 액세스 토큰 유효 시간은 1시간입니다. 만료되면 `POST /auth/refresh`에 `refreshToken`을 보내 새 토큰 쌍을 받습니다. refresh token은 마지막 재발급부터 30일 동안 유효합니다.

            자물쇠 아이콘이 없는 API는 토큰 없이 호출할 수 있습니다.

            ## 에러 응답
            에러 응답 본문은 두 가지 형식이 있습니다.

            - **`ErrorResponse`** `{ "message": "..." }`: 택배·분실 신고·알림·채팅·QR·키오스크 미스캔 기록 API의 비즈니스 에러와 요청 값 검증 실패, 관리자 초대 코드 오류, 파일 크기 초과(413), 토큰이 없거나 만료·위조된 요청(401)
            - **`DefaultErrorResponse`** `{ "timestamp", "status", "error", "path" }`: Spring 기본 에러. 권한 부족(403), 이메일 인증 API의 검증 실패, 잘못된 JSON·enum 값 등(알림 API의 잘못된 JSON은 `ErrorResponse`). 이 형식에는 에러 사유 문구가 담기지 않습니다.

            ## 토큰이 없거나 만료된 경우
            로그인이 필요한 API를 토큰 없이(또는 만료·위조된 토큰, 탈퇴한 계정의 토큰으로) 호출하면 **401**과 `ErrorResponse` 본문(`{"message": "로그인이 필요합니다."}`)이 반환됩니다. 리다이렉트는 하지 않습니다.
            401을 받으면 먼저 `POST /auth/refresh`로 재발급한 뒤 원래 요청을 다시 보내세요. 재발급이 401이면 다시 로그인시키세요.
            로그인은 했지만 권한이 없는 경우(관리자 전용 API, 남의 데이터 접근, 키오스크 계정으로 키오스크 외 API 호출)는 **403**입니다.

            ## 날짜 형식
            날짜·시간은 서버 시간 기준 `yyyy-MM-ddTHH:mm:ss` 형식의 문자열이며, 초 아래 소수점이 붙을 수 있습니다. (예: `2026-11-09T14:30:00.123456`)
            """.trimIndent()
    }
}

object ApiTags {
    const val OAUTH = "OAuth"
    const val EMAIL_AUTH = "Email Auth"
    const val USER = "User"
    const val PARCEL = "Parcel"
    const val REPORT = "Report"
    const val NOTIFICATION = "Notification"
    const val CHAT = "Chat"
    const val CHATBOT = "Chatbot"
    const val DRIVER_QR = "Driver QR"
    const val ADMIN_INVITE = "Admin Invite Code"
    const val TOKEN = "Token"
    const val KIOSK = "Kiosk"
    const val ADMIN_ACCOUNT = "Admin Account"
}
