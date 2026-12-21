package com.example.taekbaewatshongserver.domain.parcel.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Schema(description = "택배 별칭 수정 요청")
data class ParcelAliasUpdateRequest(
    @field:Schema(description = "새 별칭. 앞뒤 공백은 지우고 저장한다.", example = "운동화", requiredMode = Schema.RequiredMode.REQUIRED)
    @field:NotBlank(message = "별칭을 입력해 주세요.")
    @field:Size(max = 255, message = "별칭은 255자 이하로 입력해 주세요.")
    val alias: String,
)
