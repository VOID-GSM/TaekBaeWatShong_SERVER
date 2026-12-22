package com.example.taekbaewatshongserver.domain.driver.dto.request

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Schema(description = "택배기사 QR 발급 요청")
data class DriverQrCreateRequest(
    @field:Schema(description = "택배기사 이름 (공백 불가, 최대 255자)", example = "김택배", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    @field:NotBlank(message = "택배기사 이름을 입력해 주세요.")
    @field:Size(max = 255, message = "택배기사 이름은 255자 이하로 입력해 주세요.")
    val driverName: String,
    @field:Schema(description = "소속 택배사 (공백 불가, 최대 255자)", example = "CJ대한통운", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 255)
    @field:NotBlank(message = "택배사를 입력해 주세요.")
    @field:Size(max = 255, message = "택배사는 255자 이하로 입력해 주세요.")
    val deliveryCompany: String,
)
