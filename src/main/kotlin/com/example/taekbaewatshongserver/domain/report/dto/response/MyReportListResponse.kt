package com.example.taekbaewatshongserver.domain.report.dto.response

import com.example.taekbaewatshongserver.domain.report.entity.Report
import com.example.taekbaewatshongserver.domain.report.entity.ReportProgress
import io.swagger.v3.oas.annotations.media.Schema
import java.time.LocalDateTime

@Schema(description = "내 분실 신고 목록")
data class MyReportListResponse(
    @field:Schema(description = "분실 신고 목록 (접수 최신순)")
    val reports: List<MyReportDetail>,
) {
    @Schema(description = "내 분실 신고")
    data class MyReportDetail(
        @field:Schema(description = "분실 신고 ID", example = "1")
        val id: Long,
        @field:Schema(description = "신고한 택배 ID. 분실 신고 알림(`REPORT_PROGRESS_CHANGED`)의 `parcelId`로 이 신고를 찾는다.", example = "3")
        val parcelId: Long,
        @field:Schema(description = "운송장 번호", example = "123456789012")
        val invoiceNumber: String,
        @field:Schema(description = "택배 별칭", example = "운동화")
        val alias: String,
        @field:Schema(description = "분실 추정 시각", example = "2026-11-08T18:00:00")
        val lostEstimatedAt: LocalDateTime,
        @field:Schema(description = "분실 상황 설명", example = "보관함에 택배가 없습니다.")
        val content: String,
        @field:Schema(description = "진행 상태. RECEIVED(접수) / IN_PROGRESS(처리 중) / DONE(완료)", example = "RECEIVED")
        val progress: ReportProgress,
        @field:Schema(description = "관리자가 이 신고로 시작한 1:1 채팅방 ID (시작 전에는 null)", example = "3")
        val chatRoomId: Long? = null,
        @field:Schema(description = "접수 시각", example = "2026-11-09T14:30:00")
        val createdAt: LocalDateTime,
    ) {
        companion object {
            fun from(report: Report): MyReportDetail = MyReportDetail(
                id = report.id,
                parcelId = report.parcel.id,
                invoiceNumber = report.parcel.invoiceNumber,
                alias = report.parcel.alias,
                lostEstimatedAt = report.lostEstimatedAt,
                content = report.content,
                progress = report.progress,
                chatRoomId = report.chatRoom?.id,
                createdAt = report.createdAt,
            )
        }
    }
}
