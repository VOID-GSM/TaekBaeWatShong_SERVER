package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import java.sql.SQLException
import org.hibernate.exception.ConstraintViolationException as HibernateConstraintViolationException

/**
 * 정규화 규칙이 생기기 전에 공백·대시·보이지 않는 서식 문자가 섞인 채 저장된 운송장 번호를 서버가 뜰 때마다 정규화한다 (#87, #91).
 * 이미 정리된 행은 건드리지 않아 매번 실행해도 안전하고, 실패해도 서버 시작을 막지 않는다.
 * 빈 값이 되거나 다른 행과 번호가 겹치는 행은 건너뛰고 WARN으로 남긴다.
 * 유니크 위반이 아닌 오류(DB 연결 끊김 등)가 나면 남은 행은 시도하지 않고 전체를 멈춘다.
 * 이미 반영한 행은 행마다 커밋돼 남고, 나머지는 다음 시작 때 이어서 정리된다.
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
            log.warn("[운송장 정규화] 공백·대시·서식 문자를 지우면 빈 값이 되어 건너뜀. 직접 확인 필요 | parcelIds: {}", plan.emptyIds)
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
            } catch (e: DataIntegrityViolationException) {
                // 계획 단계 이후 다른 요청이 같은 번호를 등록했거나, 계획의 비교 키가 콜레이션과 어긋난 드문 경우다.
                // 그 밖의 예외는 잡지 않는다. 연결이 끊긴 채 행마다 커넥션 타임아웃을 기다리면 서버 준비가 늦어진다.
                failed++
                log.warn("[운송장 정규화] 유니크 제약에 걸려 건너뜀. 직접 확인 필요 | parcelId: {} | cause: {}", update.id, describeCause(e))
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

    companion object {
        /**
         * 유니크 위반의 원인을 운송장 번호 없이 요약한다.
         * MySQL 메시지("Duplicate entry '<번호>' for key ...")에는 번호가 그대로 들어 있어 메시지는 남기지 않고,
         * 제약 이름과 SQLState·에러 코드만 남긴다.
         */
        fun describeCause(e: DataIntegrityViolationException): String {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(10).toList()
            val constraint = causes.filterIsInstance<HibernateConstraintViolationException>()
                .firstNotNullOfOrNull { it.constraintName }
            val sql = causes.filterIsInstance<SQLException>().firstOrNull()
            return listOfNotNull(
                e.mostSpecificCause.javaClass.simpleName,
                constraint?.let { "constraint=$it" },
                sql?.let { "sqlState=${it.sqlState}" },
                sql?.let { "errorCode=${it.errorCode}" },
            ).joinToString(", ")
        }
    }
}
