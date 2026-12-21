package com.example.taekbaewatshongserver.domain.parcel.dto.request

import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size

@Schema(description = "택배 일괄 도착 처리 요청")
data class ParcelBulkCompleteRequest(
    @field:Schema(description = "도착 처리할 운송장 번호 (1~${MAX_SIZE}개). 공백과 하이픈은 서버가 지우고 비교하며, 지운 값이 같으면 한 번만 처리한다.", example = "[\"123456789012\", \"987654321098\"]", requiredMode = Schema.RequiredMode.REQUIRED)
    @field:NotEmpty(message = "도착 처리할 운송장 번호를 하나 이상 보내 주세요.")
    @field:Size(max = MAX_SIZE, message = "한 번에 최대 ${MAX_SIZE}개까지 도착 처리할 수 있습니다.")
    val invoiceNumbers: List<String>,
    @field:Schema(description = "모든 택배에 함께 배정할 보관 구역 (선택). A~F", example = "A")
    val zone: Zone? = null,
) {
    companion object {
        const val MAX_SIZE = 50
    }
}
