package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelListResponse
import com.example.taekbaewatshongserver.domain.parcel.dto.response.ParcelResponse
import com.example.taekbaewatshongserver.domain.parcel.entity.DeliveryStage
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.entity.Zone
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.report.dto.response.MyReportListResponse
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.service.ReportService
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.Role
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatbotToolExecutorTest {

    private val student = User(
        id = 1L,
        email = "kim2301@gsm.hs.kr",
        name = "김학생",
        provider = AuthProvider.DATAGSM,
        role = Role.STUDENT,
        studentNumber = "2301",
    )
    private val googleStudent = User(id = 2L, email = "lee@gmail.com", name = "이학생", provider = AuthProvider.GOOGLE, role = Role.STUDENT)

    private val parcelService: ParcelService = mock(ParcelService::class.java)
    private val reportService: ReportService = mock(ReportService::class.java)
    private val objectMapper = Jackson2ObjectMapperBuilder.json()
        .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .build<ObjectMapper>()
    private val executor = ChatbotToolExecutor(parcelService, reportService, objectMapper)

    private val arrivedAt = LocalDateTime.of(2026, 12, 14, 14, 30)

    private fun call(name: String, arguments: String = "{}") = LlmToolCall(id = "call-1", name = name, argumentsJson = arguments)

    private fun tree(json: String): JsonNode = objectMapper.readTree(json)

    private fun assertNoPersonalInfo(json: String) {
        listOf(student.name, student.email, "2301", "ownerName", "studentNumber", "email").forEach {
            assertFalse(json.contains(it), "도구 결과에 개인정보($it)가 들어 있다: $json")
        }
    }

    private fun parcelResponse(id: Long, alias: String, deliveryCompany: String = "CJ대한통운") = ParcelResponse(
        id = id,
        deliveryCompany = deliveryCompany,
        invoiceNumber = "12345678$id$id$id$id",
        alias = alias,
        ownerName = student.name,
        zone = Zone.A,
        status = ParcelStatus.ARRIVED,
        deliveryStage = DeliveryStage.DELIVERED,
        arrivedAt = arrivedAt,
        unclaimedDays = 1,
        elapsedSeconds = 72_000,
        isOverdue = false,
        createdAt = arrivedAt.minusDays(1),
    )

    @Test
    fun `내 택배 조회 결과에는 이름·학번·이메일·주인 이름·별칭이 없다`() {
        `when`(parcelService.getMyParcels(student, null)).thenReturn(
            ParcelListResponse(listOf(parcelResponse(1L, "운동화"), parcelResponse(2L, student.name), parcelResponse(3L, "2301 김학생 책"))),
        )

        val execution = executor.execute(student, call(ChatbotToolExecutor.GET_MY_PARCELS))

        assertTrue(execution.ok)
        assertNull(execution.handoff)
        assertNoPersonalInfo(execution.resultJson)
        val result = tree(execution.resultJson)
        assertEquals(3, result["count"].asInt())
        val first = result["parcels"][0]
        assertEquals("1111", first["invoiceSuffix"].asText())
        assertFalse(first.has("zone"))
        assertFalse(first.has("zoneDescription"))
        assertEquals(20, first["elapsedHours"].asInt())
        assertEquals(false, first["isOverdue"].asBoolean())
        assertEquals("2026-12-14T14:30:00", first["arrivedAt"].asText())
        assertEquals("CJ대한통운", first["deliveryCompany"].asText())
        result["parcels"].forEach { assertFalse(it.has("alias")) }
        assertFalse(execution.resultJson.contains("운동화"))
    }

    @Test
    fun `등록 뒤에 이름이 바뀐 학생의 옛 이름 별칭도 보내지 않는다`() {
        val renamed = User(id = 1L, email = "hong@gsm.hs.kr", name = "3201_홍길동", provider = AuthProvider.DATAGSM, role = Role.STUDENT)
        `when`(parcelService.getMyParcels(renamed, null)).thenReturn(
            ParcelListResponse(listOf("홍길동", "홍 길동", "hong@gsm.hs.kr 신발").mapIndexed { index, alias -> parcelResponse(index + 1L, alias) }),
        )

        val json = executor.execute(renamed, call(ChatbotToolExecutor.GET_MY_PARCELS)).resultJson

        assertEquals(3, tree(json)["count"].asInt())
        listOf("길동", "hong").forEach { assertFalse(json.contains(it), json) }
    }

    @Test
    fun `택배사는 서버가 아는 이름으로 바꾸고 모르는 이름은 기타 택배사로 보낸다`() {
        `when`(parcelService.getMyParcels(student, null)).thenReturn(
            ParcelListResponse(
                listOf("CJ", "우체국 택배", "로젠", "김학생 010-1234-5678").mapIndexed { index, company -> parcelResponse(index + 1L, "x", company) },
            ),
        )

        val json = executor.execute(student, call(ChatbotToolExecutor.GET_MY_PARCELS)).resultJson

        assertEquals(listOf("CJ대한통운", "우체국택배", "로젠택배", "기타 택배사"), tree(json)["parcels"].map { it["deliveryCompany"].asText() })
        assertNoPersonalInfo(json)
        assertFalse(json.contains("010"))
    }

    @Test
    fun `택배 상태 인자를 넘기면 그 상태로 조회한다`() {
        `when`(parcelService.getMyParcels(student, ParcelStatus.CLAIMED)).thenReturn(ParcelListResponse(emptyList()))

        val execution = executor.execute(student, call(ChatbotToolExecutor.GET_MY_PARCELS, """{"status":"CLAIMED"}"""))

        assertEquals(0, tree(execution.resultJson)["count"].asInt())
    }

    @Test
    fun `잘못된 인자는 예외 없이 INVALID_ARGUMENTS 결과가 된다`() {
        listOf("""{"status":"LOST"}""", "not json", """["array"]""", """{"status":3}""").forEach { arguments ->
            val execution = executor.execute(student, call(ChatbotToolExecutor.GET_MY_PARCELS, arguments))

            assertFalse(execution.ok)
            assertEquals("INVALID_ARGUMENTS", tree(execution.resultJson)["error"].asText())
        }
        verifyNoInteractions(parcelService)
    }

    @Test
    fun `모르는 도구는 UNKNOWN_TOOL 결과가 된다`() {
        val execution = executor.execute(student, call("delete_all_parcels"))

        assertFalse(execution.ok)
        assertEquals("UNKNOWN_TOOL", tree(execution.resultJson)["error"].asText())
    }

    @Test
    fun `도구 실행 중 예외는 TOOL_FAILED 결과가 된다`() {
        `when`(reportService.getMyReports(student)).thenThrow(IllegalStateException("db down"))

        val execution = executor.execute(student, call(ChatbotToolExecutor.GET_MY_REPORTS))

        assertFalse(execution.ok)
        assertEquals("""{"ok":false,"error":"TOOL_FAILED"}""", execution.resultJson)
    }

    @Test
    fun `보관 위치는 실제와 다를 수 있어 구역 조회 도구가 없다`() {
        assertEquals(UNKNOWN_TOOL_JSON, executor.execute(student, call("get_zone_summary")).resultJson)
    }

    @Test
    fun `내 분실 신고 결과에는 신고 본문과 채팅방 id를 넣지 않는다`() {
        `when`(reportService.getMyReports(student)).thenReturn(
            MyReportListResponse(
                listOf(
                    MyReportListResponse.MyReportDetail(
                        id = 3L,
                        parcelId = 3L,
                        invoiceNumber = "123456789012",
                        alias = student.name,
                        lostEstimatedAt = arrivedAt,
                        content = "2301 김학생인데 보관함에 없어요",
                        progress = ReportProgress.IN_PROGRESS,
                        chatRoomId = 77L,
                        createdAt = arrivedAt.plusDays(1),
                    ),
                ),
            ),
        )

        val execution = executor.execute(student, call(ChatbotToolExecutor.GET_MY_REPORTS))

        assertNoPersonalInfo(execution.resultJson)
        assertFalse(execution.resultJson.contains("보관함에 없어요"))
        assertFalse(execution.resultJson.contains("77"))
        val report = tree(execution.resultJson)["reports"][0]
        assertEquals("9012", report["invoiceSuffix"].asText())
        assertFalse(report.has("alias"))
        assertEquals("IN_PROGRESS", report["progress"].asText())
        assertTrue(report["hasChatRoom"].asBoolean())
    }

    @Test
    fun `연결 제안은 대상과 요약을 기록하고 실제 연결은 하지 않는다`() {
        val execution = executor.execute(
            student,
            call(ChatbotToolExecutor.REQUEST_HANDOFF, """{"target":"STUDENT_AFFAIRS","summary":"  택배가 보관 구역에 없습니다.  "}"""),
        )

        assertTrue(execution.ok)
        assertEquals(ChatbotToolExecutor.HandoffProposal(ChatbotHandoffTarget.STUDENT_AFFAIRS, "택배가 보관 구역에 없습니다."), execution.handoff)
        assertTrue(tree(execution.resultJson)["ok"].asBoolean())
        verifyNoInteractions(parcelService, reportService)
    }

    @Test
    fun `연결 제안 요약은 900자로 자르고 비어 있으면 null로 둔다`() {
        val long = executor.execute(
            student,
            call(ChatbotToolExecutor.REQUEST_HANDOFF, """{"target":"STUDENT_AFFAIRS","summary":"${"가".repeat(1000)}"}"""),
        )
        val blank = executor.execute(student, call(ChatbotToolExecutor.REQUEST_HANDOFF, """{"target":"STUDENT_AFFAIRS","summary":"   "}"""))

        assertEquals(900, long.handoff?.summary?.length)
        assertEquals(ChatbotToolExecutor.HandoffProposal(ChatbotHandoffTarget.STUDENT_AFFAIRS, null), blank.handoff)
    }

    @Test
    fun `DataGSM 계정이 아닌 학생에게는 학생회 연결을 기록하지 않는다`() {
        val execution = executor.execute(
            googleStudent,
            call(ChatbotToolExecutor.REQUEST_HANDOFF, """{"target":"STUDENT_COUNCIL","summary":"도와주세요"}"""),
        )

        assertFalse(execution.ok)
        assertNull(execution.handoff)
        assertEquals("COUNCIL_NOT_AVAILABLE", tree(execution.resultJson)["error"].asText())
    }

    @Test
    fun `연결 제안에 대상이나 요약이 없으면 INVALID_ARGUMENTS다`() {
        listOf("""{"summary":"x"}""", """{"target":"PRINCIPAL","summary":"x"}""", """{"target":"STUDENT_AFFAIRS"}""").forEach {
            val execution = executor.execute(student, call(ChatbotToolExecutor.REQUEST_HANDOFF, it))

            assertNull(execution.handoff)
            assertEquals("INVALID_ARGUMENTS", tree(execution.resultJson)["error"].asText())
        }
    }

    @Test
    fun `도구 정의는 세 가지이고 학생을 고르는 인자가 없다`() {
        assertEquals(
            listOf("get_my_parcels", "get_my_reports", "request_handoff"),
            executor.definitions.map { it.name },
        )
        val schemaJson = objectMapper.writeValueAsString(executor.definitions.map { it.parametersJsonSchema })
        listOf("userId", "studentNumber", "invoiceNumber", "email").forEach { assertFalse(schemaJson.contains(it)) }
    }

    private companion object {
        const val UNKNOWN_TOOL_JSON = """{"ok":false,"error":"UNKNOWN_TOOL"}"""
    }
}
