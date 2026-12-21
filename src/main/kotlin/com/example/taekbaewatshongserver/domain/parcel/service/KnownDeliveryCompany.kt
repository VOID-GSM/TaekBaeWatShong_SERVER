package com.example.taekbaewatshongserver.domain.parcel.service

/**
 * 서버가 인식하는 택배사. 택배사 이름은 자유 입력이라, 외부로 보낼 때는 이 목록으로 바꾼 값만 쓴다.
 *
 * @property displayName 대표 이름
 * @property smartTaekbaeCode 스마트택배 운송장 조회 API의 택배사 코드
 * @property aliases 사람들이 흔히 쓰는 다른 표기. 학생과 관리자가 택배사 이름을 직접 입력하므로 자주 쓰는 표기를 함께 인식한다.
 */
enum class KnownDeliveryCompany(val displayName: String, val smartTaekbaeCode: String, private vararg val aliases: String) {
    CJ_LOGISTICS("CJ대한통운", "04", "CJ", "CJ택배", "대한통운"),
    EPOST("우체국택배", "01", "우체국"),
    HANJIN("한진택배", "05", "한진"),
    LOTTE("롯데택배", "08", "롯데", "롯데글로벌로지스"),
    LOGEN("로젠택배", "06", "로젠"),
    GS25("GS25편의점", "24", "GS25"),
    CU("CU편의점", "46", "CU"),
    ;

    companion object {
        /** 띄어쓰기와 영문 대소문자는 무시한다. 모르는 이름이면 null. */
        fun find(name: String): KnownDeliveryCompany? {
            val normalized = name.withoutWhitespace()
            return entries.firstOrNull { company ->
                company.displayName.equals(normalized, ignoreCase = true) ||
                    company.aliases.any { it.equals(normalized, ignoreCase = true) }
            }
        }

        /** 같은 택배사인지. `CJ`와 `CJ대한통운`처럼 표기가 달라도 같고, 목록에 없는 택배사는 공백을 지운 이름이 대소문자와 관계없이 같아야 같다. */
        fun isSame(a: String, b: String): Boolean {
            val knownA = find(a)
            val knownB = find(b)
            if (knownA != null || knownB != null) return knownA == knownB
            return a.withoutWhitespace().equals(b.withoutWhitespace(), ignoreCase = true)
        }

        // 복사해 붙인 이름에는 줄바꿈 없는 공백(NBSP)이 섞여 들어오므로 일반 공백만이 아니라 모든 공백을 지운다.
        private fun String.withoutWhitespace(): String = filterNot { it.isWhitespace() }
    }
}
