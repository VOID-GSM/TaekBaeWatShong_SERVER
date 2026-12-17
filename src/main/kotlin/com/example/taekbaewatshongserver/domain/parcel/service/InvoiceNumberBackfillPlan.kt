package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelInvoiceNumber

/**
 * 정규화 이전에 저장된 운송장 번호 중 무엇을 고치고 무엇을 건너뛸지 정한 결과.
 * 건너뛴 행은 합치거나 지우지 않고 사람이 확인하도록 남긴다.
 */
data class InvoiceNumberBackfillPlan(
    val updates: List<Update>,
    val emptyIds: List<Long>,
    val collisions: List<Collision>,
    /** 이미 `''`로 저장돼 고칠 값이 없는 행. 예전 수동 마이그레이션이 남겼을 수 있고, 값은 바꾸지 않고 알리기만 한다. */
    val alreadyEmptyIds: List<Long>,
) {
    data class Update(val id: Long, val original: String, val normalized: String)

    /** 정규화하면 [normalized]가 되는 예전 행([legacyIds])과, 이미 그 값으로 저장된 행([existingIds]). */
    data class Collision(val normalized: String, val legacyIds: List<Long>, val existingIds: List<Long>)

    val isEmpty: Boolean
        get() = updates.isEmpty() && emptyIds.isEmpty() && collisions.isEmpty() && alreadyEmptyIds.isEmpty()

    /** 정규화 대상이었지만 건너뛴 예전 행 수. [alreadyEmptyIds]는 대상이 아니라서 세지 않는다. */
    val skippedCount: Int
        get() = emptyIds.size + collisions.sumOf { it.legacyIds.size }

    companion object {
        fun of(rows: List<ParcelInvoiceNumber>): InvoiceNumberBackfillPlan {
            val (legacy, normalized) = rows
                .map { it to Parcel.stripInvoiceNumber(it.invoiceNumber) }
                .partition { (row, stripped) -> row.invoiceNumber != stripped }
            val existingIdsByValue = normalized.groupBy({ it.first.invoiceNumber }, { it.first.id })
            val (empty, nonEmpty) = legacy.partition { (_, stripped) -> stripped.isEmpty() }

            val updates = mutableListOf<Update>()
            val collisions = mutableListOf<Collision>()
            nonEmpty.groupBy({ it.second }, { it.first }).forEach { (value, group) ->
                val existingIds = existingIdsByValue[value].orEmpty()
                if (group.size == 1 && existingIds.isEmpty()) {
                    val row = group.single()
                    updates += Update(row.id, row.invoiceNumber, value)
                } else {
                    collisions += Collision(value, group.map { it.id }.sorted(), existingIds.sorted())
                }
            }

            return InvoiceNumberBackfillPlan(
                updates = updates.sortedBy { it.id },
                emptyIds = empty.map { it.first.id }.sorted(),
                collisions = collisions.sortedBy { it.legacyIds.first() },
                alreadyEmptyIds = normalized.filter { (row, _) -> row.invoiceNumber.isEmpty() }.map { it.first.id }.sorted(),
            )
        }
    }
}
