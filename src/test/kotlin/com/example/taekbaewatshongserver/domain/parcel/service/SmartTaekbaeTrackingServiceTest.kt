package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.ResponseCreator
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.test.assertEquals

/** 실제 네트워크 호출 없이 MockRestServiceServer로 스마트택배 응답을 흉내 낸다. */
class SmartTaekbaeTrackingServiceTest {

    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()

    private fun service(apiKey: String = "test-key") = SmartTaekbaeTrackingService(apiKey, Jackson2ObjectMapperBuilder.json().build<ObjectMapper>(), builder.build())

    private fun trackWith(response: ResponseCreator): TrackingResult {
        server.reset()
        server.expect(requestTo(URL)).andRespond(response)
        return service().track("CJ대한통운", "123456789012")
    }

    private fun success(body: String) = withSuccess(body, MediaType.APPLICATION_JSON)

    private fun error(code: String) = withStatus(HttpStatus.BAD_REQUEST)
        .contentType(MediaType.APPLICATION_JSON)
        .body("""{"status":false,"msg":"오류","code":"$code"}""")

    @Test
    fun `키를 URL이 아니라 본문에 담아 POST로 보낸다`() {
        server.expect(requestTo(URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.t_key").value("test-key"))
            .andExpect(jsonPath("$.t_code").value("04"))
            .andExpect(jsonPath("$.t_invoice").value("123456789012"))
            .andRespond(success("""{"level":3,"complete":false,"completeYN":"N","trackingDetails":[{"manName":"기사"}]}"""))

        assertEquals(TrackingResult.Found(DeliveryStage.IN_TRANSIT), service().track("CJ 대한통운", "123456789012"))
        server.verify()
    }

    @Test
    fun `완료 여부나 6단계 중 하나라도 완료면 배송 완료다`() {
        listOf(
            """{"level":6,"complete":false,"completeYN":"N"}""",
            """{"level":5,"complete":true}""",
            """{"level":5,"completeYN":"Y"}""",
        ).forEach { assertEquals(TrackingResult.Found(DeliveryStage.DELIVERED), trackWith(success(it)), it) }
    }

    @Test
    fun `배송 정보가 아직 없으면 단계 없이 조회 성공이다`() {
        assertEquals(TrackingResult.Found(null), trackWith(success("""{"level":0,"result":"N","complete":false}""")))
    }

    @Test
    fun `오류 코드 104만 잘못된 운송장으로 본다`() {
        assertEquals(TrackingResult.InvalidInvoice, trackWith(error("104")))
        assertEquals(TrackingResult.InvalidInvoice, trackWith(success("""{"status":false,"msg":"오류","code":"104"}""")))
    }

    @Test
    fun `키 문제와 서버 장애는 전체 실패, 운송장별 문제는 해당 건만 실패다`() {
        listOf("101", "102", "103").forEach { assertEquals(TrackingResult.Unavailable(affectsAll = true), trackWith(error(it)), it) }
        listOf("105", "106").forEach { assertEquals(TrackingResult.Unavailable(affectsAll = false), trackWith(error(it)), it) }
        assertEquals(TrackingResult.Unavailable(affectsAll = true), trackWith(withStatus(HttpStatus.BAD_GATEWAY).body("<html>")))
        listOf(ConnectException(), NoRouteToHostException(), UnknownHostException()).forEach {
            assertEquals(TrackingResult.Unavailable(affectsAll = true), trackWith(withException(it)), it.toString())
        }
    }

    @Test
    fun `응답이 늦거나 해석할 수 없으면 해당 건만 실패다`() {
        listOf(withException(SocketTimeoutException()), success(""), success("<html>")).forEach {
            assertEquals(TrackingResult.Unavailable(affectsAll = false), trackWith(it))
        }
    }

    @Test
    fun `키가 없거나 모르는 택배사면 요청을 보내지 않는다`() {
        assertEquals(TrackingResult.Unavailable(affectsAll = true), service(apiKey = "").track("CJ대한통운", "123456789012"))
        assertEquals(TrackingResult.Unavailable(affectsAll = false), service().track("쿠팡", "123456789012"))
        server.verify()
    }

    companion object {
        private const val URL = "https://info.sweettracker.co.kr/api/v1/trackingInfo"
    }
}
