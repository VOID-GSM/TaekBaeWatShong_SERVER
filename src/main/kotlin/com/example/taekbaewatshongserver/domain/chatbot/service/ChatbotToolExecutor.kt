package com.example.taekbaewatshongserver.domain.chatbot.service

import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotHandoffTarget
import com.example.taekbaewatshongserver.domain.chatbot.entity.ChatbotMessage
import com.example.taekbaewatshongserver.domain.parcel.entity.ParcelStatus
import com.example.taekbaewatshongserver.domain.parcel.service.KnownDeliveryCompany
import com.example.taekbaewatshongserver.domain.parcel.service.ParcelService
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import com.example.taekbaewatshongserver.domain.report.service.ReportService
import com.example.taekbaewatshongserver.domain.user.entity.AuthProvider
import com.example.taekbaewatshongserver.domain.user.entity.User
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.LocalDateTime

/**
 * 챗봇 도구 정의와 실행.
 *
 * 모든 도구는 현재 로그인한 학생 본인의 데이터만 다룬다. 남의 데이터를 찾는 인자는 없다.
 * 기록된 보관 구역은 실제 위치와 다를 수 있어 결과에 넣지 않는다. 학생에게는 도착 여부만 알려 준다.
 * 결과에는 이름·학번·이메일을 넣지 않는다. 기존 응답 DTO(ownerName, 신고 본문 포함)를 그대로 직렬화하지 않고 도구 전용 형태로 옮긴다.
 * 별칭은 학생이 자유롭게 쓰고, 비워 두면 등록 당시 이름이 저장되므로 아예 보내지 않는다. 택배는 택배사·운송장 끝 4자리·상태·구역으로 구분한다.
 * 실행 실패는 예외 대신 `{"ok":false,...}` 결과로 돌려준다. 로그에는 도구 이름·소요 시간·성공 여부만 남긴다.
 */
@Component
class ChatbotToolExecutor(
    private val parcelService: ParcelService,
    private val reportService: ReportService,
    private val objectMapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    val definitions: List<LlmToolDefinition> = listOf(
        LlmToolDefinition(
            name = GET_MY_PARCELS,
            description = "학생 본인의 택배 목록과 도착 여부(상태)를 조회한다. 보관 위치는 알 수 없다. 수령 완료 택배는 최근 3일 것만 나온다.",
            parametersJsonSchema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "status" to mapOf(
                        "type" to "string",
                        "enum" to ParcelStatus.entries.map { it.name },
                        "description" to "PENDING=도착 예정, ARRIVED=도착해 보관 중, CLAIMED=수령 완료(최근 3일). 생략하면 전체",
                    ),
                ),
                "required" to emptyList<String>(),
                "additionalProperties" to false,
            ),
        ),
        LlmToolDefinition(
            name = GET_MY_REPORTS,
            description = "학생 본인의 분실 신고 목록과 진행 상태를 조회한다.",
            parametersJsonSchema = emptyObjectSchema(),
        ),
        LlmToolDefinition(
            name = REQUEST_HANDOFF,
            description = "사람 담당자 연결을 제안한다. 학생이 제안받은 방법을 해 봤는데도 해결되지 않을 때 부른다. 실제 연결은 학생이 화면의 버튼을 눌러야 이루어진다.",
            parametersJsonSchema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "target" to mapOf(
                        "type" to "string",
                        "enum" to ChatbotHandoffTarget.entries.map { it.name },
                        "description" to "STUDENT_AFFAIRS=학생부(학생생활안전부 선생님): 분실·파손·택배 분쟁·규정 문의. " +
                            "STUDENT_COUNCIL=학생회: 보관 장소 이용·택배 찾기 도움 등 학생 간 도움. " +
                            "VOID_TEAM=팀보이드(택배왔숑 개발팀): 앱 오류·로그인 문제·기능 제안 등 서비스 자체에 대한 문의",
                    ),
                    "summary" to mapOf(
                        "type" to "string",
                        "maxLength" to ChatbotMessage.MAX_SUMMARY_LENGTH,
                        "description" to "담당자에게 보낼 상담 요약. 학생 이름·학번·이메일을 넣지 말 것",
                    ),
                ),
                "required" to listOf("target", "summary"),
                "additionalProperties" to false,
            ),
        ),
    )

    fun execute(user: User, call: LlmToolCall): ToolExecution {
        val startedAt = System.nanoTime()
        // 도구 이름은 LLM이 쓴 값이라, 정의에 없는 이름은 로그에 그대로 남기지 않는다.
        val loggedName = call.name.takeIf { name -> definitions.any { it.name == name } } ?: UNKNOWN_TOOL
        val execution = try {
            val arguments = parseArguments(call.argumentsJson)
            if (arguments == null) {
                failed(INVALID_ARGUMENTS)
            } else {
                when (call.name) {
                    GET_MY_PARCELS -> getMyParcels(user, arguments)
                    GET_MY_REPORTS -> getMyReports(user)
                    REQUEST_HANDOFF -> requestHandoff(user, arguments)
                    else -> failed(UNKNOWN_TOOL)
                }
            }
        } catch (e: RuntimeException) {
            log.error("[챗봇 도구] 실행 실패 | tool: {} | error: {}", loggedName, e.javaClass.simpleName)
            failed(TOOL_FAILED)
        }
        val elapsedMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis()
        log.info("[챗봇 도구] tool: {} | {}ms | ok: {}", loggedName, elapsedMs, execution.ok)
        return execution
    }

    private fun getMyParcels(user: User, arguments: JsonNode): ToolExecution {
        val statusNode = arguments.get("status")
        val status = if (statusNode == null || statusNode.isNull) {
            null
        } else {
            statusNode.textValue()?.let { value -> ParcelStatus.entries.firstOrNull { it.name == value } }
                ?: return failed(INVALID_ARGUMENTS)
        }

        val parcels = parcelService.getMyParcels(user, status).parcels.take(MAX_PARCELS).map {
            ParcelItem(
                id = it.id,
                invoiceSuffix = it.invoiceNumber.takeLast(INVOICE_SUFFIX_LENGTH),
                deliveryCompany = carrierLabel(it.deliveryCompany),
                status = it.status,
                arrivedAt = it.arrivedAt,
                claimedAt = it.claimedAt,
                elapsedHours = it.elapsedSeconds?.div(SECONDS_PER_HOUR),
                isOverdue = it.isOverdue,
            )
        }
        return ToolExecution(json(ParcelsResult(count = parcels.size, parcels = parcels)))
    }

    private fun getMyReports(user: User): ToolExecution {
        val reports = reportService.getMyReports(user).reports.take(MAX_REPORTS).map {
            ReportItem(
                id = it.id,
                invoiceSuffix = it.invoiceNumber.takeLast(INVOICE_SUFFIX_LENGTH),
                lostEstimatedAt = it.lostEstimatedAt,
                progress = it.progress,
                hasChatRoom = it.chatRoomId != null,
                createdAt = it.createdAt,
            )
        }
        return ToolExecution(json(ReportsResult(count = reports.size, reports = reports)))
    }

    private fun requestHandoff(user: User, arguments: JsonNode): ToolExecution {
        val target = arguments.get("target")?.textValue()
            ?.let { value -> ChatbotHandoffTarget.entries.firstOrNull { it.name == value } }
            ?: return failed(INVALID_ARGUMENTS)
        val summaryNode = arguments.get("summary")
        if (summaryNode == null || !summaryNode.isTextual) {
            return failed(INVALID_ARGUMENTS)
        }

        if (target == ChatbotHandoffTarget.STUDENT_COUNCIL && user.provider != AuthProvider.DATAGSM) {
            return ToolExecution(
                json(
                    mapOf(
                        "ok" to false,
                        "error" to "COUNCIL_NOT_AVAILABLE",
                        "message" to "이 학생은 학생회 연결을 쓸 수 없습니다. 학생부 연결을 제안하세요.",
                    ),
                ),
                ok = false,
            )
        }

        val summary = summaryNode.textValue().trim().take(ChatbotMessage.MAX_SUMMARY_LENGTH).ifBlank { null }
        return ToolExecution(
            resultJson = json(mapOf("ok" to true, "message" to "학생 화면에 연결 버튼이 표시됩니다. 학생이 버튼을 눌러야 연결됩니다.")),
            handoff = HandoffProposal(target = target, summary = summary),
        )
    }

    // 택배사 이름도 자유 입력이라 서버가 아는 이름으로 바꿔서만 보낸다.
    private fun carrierLabel(deliveryCompany: String): String = KnownDeliveryCompany.find(deliveryCompany)?.displayName ?: UNKNOWN_CARRIER

    private fun parseArguments(argumentsJson: String): JsonNode? = try {
        objectMapper.readTree(argumentsJson.ifBlank { "{}" })?.takeIf { it.isObject }
    } catch (e: Exception) {
        null
    }

    private fun failed(code: String): ToolExecution = ToolExecution(json(mapOf("ok" to false, "error" to code)), ok = false)

    private fun json(value: Any): String = objectMapper.writeValueAsString(value)

    data class ToolExecution(
        val resultJson: String,
        val handoff: HandoffProposal? = null,
        val ok: Boolean = true,
    )

    data class HandoffProposal(val target: ChatbotHandoffTarget, val summary: String?)

    internal data class ParcelsResult(val count: Int, val parcels: List<ParcelItem>)

    internal data class ParcelItem(
        val id: Long,
        val invoiceSuffix: String,
        val deliveryCompany: String,
        val status: ParcelStatus,
        val arrivedAt: LocalDateTime?,
        val claimedAt: LocalDateTime?,
        val elapsedHours: Long?,
        val isOverdue: Boolean,
    )

    internal data class ReportsResult(val count: Int, val reports: List<ReportItem>)

    internal data class ReportItem(
        val id: Long,
        val invoiceSuffix: String,
        val lostEstimatedAt: LocalDateTime,
        val progress: ReportProgress,
        val hasChatRoom: Boolean,
        val createdAt: LocalDateTime,
    )

    companion object {
        const val GET_MY_PARCELS = "get_my_parcels"
        const val GET_MY_REPORTS = "get_my_reports"
        const val REQUEST_HANDOFF = "request_handoff"

        const val UNKNOWN_TOOL = "UNKNOWN_TOOL"
        const val INVALID_ARGUMENTS = "INVALID_ARGUMENTS"
        const val TOOL_FAILED = "TOOL_FAILED"

        const val UNKNOWN_CARRIER = "기타 택배사"

        private const val MAX_PARCELS = 20
        private const val MAX_REPORTS = 10
        private const val INVOICE_SUFFIX_LENGTH = 4
        private const val SECONDS_PER_HOUR = 3600L

        private fun emptyObjectSchema(): Map<String, Any> = mapOf(
            "type" to "object",
            "properties" to emptyMap<String, Any>(),
            "required" to emptyList<String>(),
            "additionalProperties" to false,
        )
    }
}
