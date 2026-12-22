package com.example.taekbaewatshongserver.domain.report.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDateTime

@Schema(description = "분실 신고 접수 요청")
data class ReportCreateRequest(
    @field:Schema(description = "분실된 택배의 운송장 번호. 본인이 등록한 택배여야 한다. 공백과 하이픈은 서버가 지우고 비교하며, 지우고 남는 값이 없으면 400으로 거부한다.", example = "123456789012", requiredMode = Schema.RequiredMode.REQUIRED)
    val invoiceNumber: String,
    @field:Schema(description = "분실 추정 시각 (`yyyy-MM-ddTHH:mm:ss`)", example = "2026-11-08T18:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
    val lostEstimatedAt: LocalDateTime,
    @field:Schema(description = "분실 상황 설명 (공백만은 불가, 최대 ${MAX_CONTENT_LENGTH}자)", example = "보관함에 택배가 없습니다.", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = MAX_CONTENT_LENGTH)
    @field:NotBlank(message = "분실 상황 설명을 입력해 주세요.")
    @field:Size(max = MAX_CONTENT_LENGTH, message = "분실 상황 설명은 ${MAX_CONTENT_LENGTH}자 이하로 입력해 주세요.")
    val content: String,
) {
    companion object {
        const val MAX_CONTENT_LENGTH = 1000
    }
}
