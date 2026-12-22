package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class KioskException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class InvalidImage(
        message: String = "JPEG 형식의 사진만 올릴 수 있습니다.",
    ) : KioskException(HttpStatus.BAD_REQUEST, message)

    class ImageTooLarge(
        message: String = "파일 크기는 2MB 이하여야 합니다.",
    ) : KioskException(HttpStatus.PAYLOAD_TOO_LARGE, message)

    class InvalidOccurredAt(
        message: String = "촬영 시각(occurredAt) 형식이 올바르지 않습니다. 예: 2026-12-16T14:30:00",
    ) : KioskException(HttpStatus.BAD_REQUEST, message)

    class InvalidEventId(
        message: String = "사건 ID(eventId)는 64자 이하여야 합니다.",
    ) : KioskException(HttpStatus.BAD_REQUEST, message)

    class InvalidParcelIds(
        message: String = "택배 ID에는 null을 넣을 수 없습니다.",
    ) : KioskException(HttpStatus.BAD_REQUEST, message)

    class InvalidSession(
        message: String = "키오스크 세션이 없거나 만료되었습니다. QR을 다시 스캔해 주세요.",
    ) : KioskException(HttpStatus.UNAUTHORIZED, message)

    class NotFound(
        message: String = "존재하지 않거나 보관 기간이 지난 기록입니다.",
    ) : KioskException(HttpStatus.NOT_FOUND, message)
}
