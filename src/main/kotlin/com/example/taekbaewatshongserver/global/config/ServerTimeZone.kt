package com.example.taekbaewatshongserver.global.config

/**
 * 서버가 시각을 만들고 해석하는 기준 시간대.
 * 응답의 `LocalDateTime`에는 오프셋이 없고 앱은 이를 KST로 해석하므로, 서버도 같은 시간대로 고정한다.
 */
object ServerTimeZone {
    const val ID = "Asia/Seoul"
}
