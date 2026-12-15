package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.response.ApickTrackingResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.time.Duration

@Service
class ApickTrackingService(
    @Value("\${apick.api-key}")
    private val apiKey: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val restClient: RestClient = RestClient.builder()
        .baseUrl("https://apick.app/rest")
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(3))
                setReadTimeout(Duration.ofSeconds(3))
            },
        )
        .build()

    fun validateInvoice(deliveryCompany: String, invoiceNumber: String): Boolean {
        if (apiKey.isBlank() || apiKey == "dummy-key") {
            log.warn("APICK API 키가 설정되지 않아 운송장 검증을 패스합니다.")
            return true
        }

        val companyCode = convertCompanyToCode(deliveryCompany)

        return try {
            val response = restClient.get()
                .uri("/parcel_tracking?invoice_number={invoiceNumber}&delivery_company={companyCode}", invoiceNumber, companyCode)
                .header("CLOB-API-KEY", apiKey)
                .retrieve()
                .body(ApickTrackingResponse::class.java)

            response?.success == true && response.data != null
        } catch (e: RestClientResponseException) {
            log.error("APICK API 응답 에러 발생 (HTTP ${e.statusCode}): ${e.responseBodyAsString}", e)

            val statusValue = e.statusCode.value()
            if (e.statusCode.is5xxServerError || statusValue == 401 || statusValue == 403 || statusValue == 429) {
                log.warn("APICK 연동 장애(HTTP $statusValue)로 인해 운송장 검증을 임시 통과(Bypass)합니다. [운송장: $invoiceNumber]")
                return true
            }
            false
        } catch (e: Exception) {
            log.error("APICK API 연동 중 네트워크/시스템 오류 발생: ${e.message}", e)
            log.warn("외부 API 연동 실패로 인해 운송장 검증을 임시 통과(Bypass)합니다. [운송장: $invoiceNumber]")
            true
        }
    }

    private fun convertCompanyToCode(companyName: String): String = KnownDeliveryCompany.find(companyName)?.apickCode ?: companyName
}
