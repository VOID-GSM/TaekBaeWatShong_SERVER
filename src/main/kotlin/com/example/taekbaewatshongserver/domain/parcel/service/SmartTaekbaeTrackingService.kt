package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.dto.response.SmartTaekbaeTrackingResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.time.Duration

/**
 * 스마트택배(스윗트래커) 운송장 조회. 스펙: https://info.sweettracker.co.kr/apidoc
 *
 * GET 조회는 종료 예정이고 키가 URL에 남으므로 POST만 쓴다.
 * 응답에는 배송 기사 이름·전화번호가 들어 있어 본문을 로그에 남기지 않는다.
 */
@Service
class SmartTaekbaeTrackingService internal constructor(
    private val apiKey: String,
    private val objectMapper: ObjectMapper,
    private val restClient: RestClient,
) {
    @Autowired
    constructor(
        @Value("\${smart-taekbae.api-key}") apiKey: String,
        objectMapper: ObjectMapper,
    ) : this(apiKey, objectMapper, defaultRestClient())

    private val log = LoggerFactory.getLogger(javaClass)

    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    init {
        if (!isConfigured) {
            log.warn("[배송 조회] SMART_TAEKBAE_API_KEY가 없어 운송장 검증과 배송 단계 조회를 하지 않습니다.")
        }
    }

    fun track(deliveryCompany: String, invoiceNumber: String): TrackingResult {
        if (!isConfigured) return TrackingResult.Unavailable(affectsAll = true)

        val companyCode = KnownDeliveryCompany.find(deliveryCompany)?.smartTaekbaeCode
            ?: return TrackingResult.Unavailable(affectsAll = false)

        return try {
            toResult(request(companyCode, invoiceNumber), invoiceNumber)
        } catch (e: RestClientResponseException) {
            handleHttpError(e, invoiceNumber)
        } catch (e: Exception) {
            log.warn("[배송 조회] 호출 실패 | 운송장: {} | error: {}", invoiceNumber, e.javaClass.simpleName)
            TrackingResult.Unavailable(affectsAll = isConnectionFailure(e))
        }
    }

    // 응답 지연이나 해석 실패는 그 운송장이나 택배사만의 문제일 수 있어, 서버에 연결하지 못한 경우만 전체 장애로 본다.
    private fun isConnectionFailure(e: Exception): Boolean = when (e.cause) {
        is ConnectException, is NoRouteToHostException, is UnknownHostException -> true
        else -> false
    }

    private fun request(companyCode: String, invoiceNumber: String): String? = restClient.post()
        .uri(TRACKING_URL)
        .contentType(MediaType.APPLICATION_JSON)
        .accept(MediaType.APPLICATION_JSON)
        .body(mapOf("t_key" to apiKey, "t_code" to companyCode, "t_invoice" to invoiceNumber))
        .retrieve()
        .body(String::class.java)

    private fun toResult(body: String?, invoiceNumber: String): TrackingResult {
        val response = objectMapper.readValue(body.orEmpty(), SmartTaekbaeTrackingResponse::class.java)
        if (response.code != null) return handleErrorCode(response, invoiceNumber)

        val delivered = response.complete == true || response.completeYN == "Y"
        return TrackingResult.Found(if (delivered) DeliveryStage.DELIVERED else DeliveryStage.fromLevel(response.level))
    }

    // 오류 코드는 4xx 응답의 본문에 담겨 온다.
    private fun handleHttpError(e: RestClientResponseException, invoiceNumber: String): TrackingResult {
        val response = try {
            objectMapper.readValue(e.getResponseBodyAsString(Charsets.UTF_8), SmartTaekbaeTrackingResponse::class.java)
        } catch (_: Exception) {
            null
        }
        if (response?.code != null) return handleErrorCode(response, invoiceNumber)

        log.warn("[배송 조회] HTTP {} | 운송장: {}", e.statusCode.value(), invoiceNumber)
        return TrackingResult.Unavailable(affectsAll = true)
    }

    private fun handleErrorCode(response: SmartTaekbaeTrackingResponse, invoiceNumber: String): TrackingResult {
        log.warn("[배송 조회] 조회 실패 | 운송장: {} | code: {} | msg: {}", invoiceNumber, response.code, response.msg)
        return when (response.code) {
            CODE_INVALID_INVOICE -> TrackingResult.InvalidInvoice
            in KEY_ERROR_CODES -> TrackingResult.Unavailable(affectsAll = true)
            else -> TrackingResult.Unavailable(affectsAll = false)
        }
    }

    companion object {
        private const val TRACKING_URL = "https://info.sweettracker.co.kr/api/v1/trackingInfo"
        private const val CODE_INVALID_INVOICE = "104"

        // 101 없는 키, 102 만료된 키, 103 키 사용량 초과
        private val KEY_ERROR_CODES = setOf("101", "102", "103")

        private fun defaultRestClient(): RestClient = RestClient.builder()
            .requestFactory(
                SimpleClientHttpRequestFactory().apply {
                    setConnectTimeout(Duration.ofSeconds(3))
                    setReadTimeout(Duration.ofSeconds(5))
                },
            )
            .build()
    }
}
