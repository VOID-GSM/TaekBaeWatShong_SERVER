package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * PR #68 이전에 공백·대시가 섞인 채 저장된 운송장 번호를 서버가 뜰 때마다 정규화한다 (#87).
 * 이미 정리된 행은 건드리지 않아 매번 실행해도 안전하고, 실패해도 서버 시작을 막지 않는다.
 * 빈 값이 되거나 다른 행과 번호가 겹치는 행은 건너뛰고 WARN으로 남긴다.
 * 수동 확인·정리는 docs/migrations/2026-12-09-normalize-invoice-number.sql 참고.
 */
@Component
class InvoiceNumberBackfill(
    private val parcelRepository: ParcelRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @EventListener(ApplicationReadyEvent::class)
    fun onApplicationReady() {
        try {
            backfill()
        } catch (e: Exception) {
            log.error("[운송장 정규화] 실패. 서버는 계속 동작하며 다음 시작 때 다시 시도합니다.", e)
        }
    }

    /** @return 실제로 바꾼 행 수 */
    fun backfill(): Int {
        val plan = InvoiceNumberBackfillPlan.of(parcelRepository.findAllInvoiceNumbers())
        if (plan.isEmpty) {
            log.debug("[운송장 정규화] 정리할 예전 운송장 번호 없음")
            return 0
        }

        if (plan.alreadyEmptyIds.isNotEmpty()) {
            log.warn("[운송장 정규화] 빈 값으로 저장돼 조회되지 않는 택배. 직접 확인 필요 | parcelIds: {}", plan.alreadyEmptyIds)
        }
        if (plan.emptyIds.isNotEmpty()) {
            log.warn("[운송장 정규화] 공백·대시를 지우면 빈 값이 되어 건너뜀. 직접 확인 필요 | parcelIds: {}", plan.emptyIds)
        }
        plan.collisions.forEach {
            log.warn(
                "[운송장 정규화] 정규화하면 다른 택배와 번호가 같아져 건너뜀. 직접 확인 필요 | parcelIds: {} | existingParcelIds: {}",
                it.legacyIds,
                it.existingIds,
            )
        }

        var normalized = 0
        var changedMeanwhile = 0
        var failed = 0
        for (update in plan.updates) {
            try {
                // 읽은 뒤 다른 요청이 번호를 바꿨으면 원래 값 조건에 걸리지 않아 0건이다.
                val updated = parcelRepository.replaceInvoiceNumber(update.id, update.original, update.normalized)
                if (updated > 0) normalized++ else changedMeanwhile++
            } catch (e: Exception) {
                // 대소문자를 구분하지 않는 콜레이션이면 계획 단계에서 못 본 중복이 유니크 제약에 걸릴 수 있다.
                failed++
                log.warn("[운송장 정규화] 반영 실패로 건너뜀. 직접 확인 필요 | parcelId: {} | error: {}", update.id, e.javaClass.simpleName)
            }
        }

        log.info(
            "[운송장 정규화] 정규화 {}건, 건너뜀 {}건, 읽은 뒤 바뀌어 반영 안 됨 {}건",
            normalized,
            plan.skippedCount + failed,
            changedMeanwhile,
        )
        return normalized
    }
}
