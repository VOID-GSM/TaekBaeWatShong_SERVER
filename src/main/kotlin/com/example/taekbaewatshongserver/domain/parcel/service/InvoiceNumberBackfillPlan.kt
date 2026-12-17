package com.example.taekbaewatshongserver.domain.parcel.service

import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.parcel.repository.ParcelInvoiceNumber
import java.text.Normalizer
import java.util.Locale

/**
 * 정규화 이전에 저장된 운송장 번호 중 무엇을 고치고 무엇을 건너뛸지 정한 결과.
 * 건너뛴 행은 합치거나 지우지 않고 사람이 확인하도록 남긴다.
 *
 * 겹침은 [comparisonKey]로 판단한다. `parcels.invoice_number`는 대소문자·악센트를 무시하는 `_ai_ci` 콜레이션이라
 * 유니크 인덱스가 `ab1`과 `AB1`을 같은 값으로 보기 때문이다.
 */
data class InvoiceNumberBackfillPlan(
    val updates: List<Update>,
    val emptyIds: List<Long>,
    val collisions: List<Collision>,
    /** 이미 `''`로 저장돼 고칠 값이 없는 행. 예전 수동 마이그레이션이 남겼을 수 있고, 값은 바꾸지 않고 알리기만 한다. */
    val alreadyEmptyIds: List<Long>,
) {
    data class Update(val id: Long, val original: String, val normalized: String)

    /** 정규화하면 DB 비교로 [key]와 같은 값이 되는 예전 행([legacyIds])과, 이미 그런 값으로 저장된 행([existingIds]). */
    data class Collision(val key: String, val legacyIds: List<Long>, val existingIds: List<Long>)

    val isEmpty: Boolean
        get() = updates.isEmpty() && emptyIds.isEmpty() && collisions.isEmpty() && alreadyEmptyIds.isEmpty()

    /** 정규화 대상이었지만 건너뛴 예전 행 수. [alreadyEmptyIds]는 대상이 아니라서 세지 않는다. */
    val skippedCount: Int
        get() = emptyIds.size + collisions.sumOf { it.legacyIds.size }

    companion object {
        private val COMBINING_MARKS = Regex("\\p{M}+")

        /**
         * `utf8mb4_0900_ai_ci`가 같다고 보는 값을 같은 키로 모은다.
         * 호환 분해(NFKD)로 전각 문자를 반각으로 펴고 악센트 기호를 떼어 낸 뒤 소문자로 바꾼다.
         * 운송장 번호는 사실상 ASCII 영숫자라 이 정도면 콜레이션과 어긋나지 않고,
         * 그래도 어긋나는 드문 값은 행 단위 반영에서 유니크 위반으로 걸러진다.
         */
        fun comparisonKey(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)

        fun of(rows: List<ParcelInvoiceNumber>): InvoiceNumberBackfillPlan {
            val (legacy, normalized) = rows
                .map { it to Parcel.stripInvoiceNumber(it.invoiceNumber) }
                .partition { (row, stripped) -> row.invoiceNumber != stripped }
            val existingIdsByKey = normalized.groupBy({ comparisonKey(it.first.invoiceNumber) }, { it.first.id })
            val (empty, nonEmpty) = legacy.partition { (_, stripped) -> stripped.isEmpty() }

            val updates = mutableListOf<Update>()
            val collisions = mutableListOf<Collision>()
            nonEmpty.groupBy { (_, stripped) -> comparisonKey(stripped) }.forEach { (key, group) ->
                val existingIds = existingIdsByKey[key].orEmpty()
                if (group.size == 1 && existingIds.isEmpty()) {
                    val (row, stripped) = group.single()
                    updates += Update(row.id, row.invoiceNumber, stripped)
                } else {
                    collisions += Collision(key, group.map { it.first.id }.sorted(), existingIds.sorted())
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
