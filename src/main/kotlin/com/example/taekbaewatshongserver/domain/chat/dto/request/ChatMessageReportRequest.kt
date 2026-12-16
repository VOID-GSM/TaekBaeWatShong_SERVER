package com.example.taekbaewatshongserver.domain.chat.dto.request

import com.example.taekbaewatshongserver.domain.chat.entity.ChatReportReason
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Size

@Schema(description = "채팅 메시지 신고 요청")
data class ChatMessageReportRequest(
    @field:Schema(description = "신고 사유. SPAM(스팸·광고) / ABUSE(욕설·비하·괴롭힘) / SEXUAL(음란·선정적인 내용) / FRAUD(사기·거짓 정보) / PERSONAL_INFO(개인정보 노출) / OTHER(기타)", example = "ABUSE", requiredMode = Schema.RequiredMode.REQUIRED)
    val reason: ChatReportReason,
    @field:Schema(description = "추가 설명 (선택, 최대 500자). 앞뒤 공백은 제거되고 비어 있으면 null로 저장된다.", example = "계속 욕설을 보냅니다.", maxLength = 500)
    @field:Size(max = 500, message = "추가 설명은 500자까지 입력할 수 있습니다.")
    val detail: String? = null,
)
