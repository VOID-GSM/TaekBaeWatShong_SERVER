package com.example.taekbaewatshongserver.domain.parcel.service

/**
 * 서버가 인식하는 택배사. 택배사 이름은 자유 입력이라, 외부로 보낼 때는 이 목록으로 바꾼 값만 쓴다.
 *
 * @property displayName 대표 이름
 * @property apickCode APICK 운송장 조회 API의 택배사 코드
 */
enum class KnownDeliveryCompany(val displayName: String, val apickCode: String, private val shortName: String) {
    CJ_LOGISTICS("CJ대한통운", "cjlogistics", "CJ"),
    EPOST("우체국택배", "epost", "우체국"),
    HANJIN("한진택배", "hanjin", "한진"),
    LOTTE("롯데택배", "lotte", "롯데"),
    LOGEN("로젠택배", "logen", "로젠"),
    GS25("GS25편의점", "cvsnet", "GS25"),
    CU("CU편의점", "cupost", "CU"),
    ;

    companion object {
        /** 띄어쓰기는 무시한다. 모르는 이름이면 null. */
        fun find(name: String): KnownDeliveryCompany? {
            val normalized = name.replace(" ", "")
            return entries.firstOrNull { it.displayName == normalized || it.shortName == normalized }
        }
    }
}
