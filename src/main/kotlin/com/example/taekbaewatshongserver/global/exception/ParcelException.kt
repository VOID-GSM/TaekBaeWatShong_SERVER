package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class ParcelException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class NotFound(
        message: String = "해당 택배를 찾을 수 없습니다.",
    ) : ParcelException(HttpStatus.NOT_FOUND, message)

    class InvalidInvoice(
        message: String = "유효하지 않은 운송장 번호입니다.",
    ) : ParcelException(HttpStatus.BAD_REQUEST, message)

    class Conflict(
        message: String = "이미 존재하는 운송장 번호입니다.",
    ) : ParcelException(HttpStatus.CONFLICT, message)

    class ClaimerNotAllowed(
        message: String = "택배 주인이나 주인이 지정한 대리 수령인만 가져갈 수 있습니다.",
    ) : ParcelException(HttpStatus.FORBIDDEN, message)

    class InvalidDelegate(
        message: String = "대리 수령인으로 지정할 수 없는 사용자입니다.",
    ) : ParcelException(HttpStatus.BAD_REQUEST, message)

    class InvalidKeyword(
        message: String = "검색어를 두 글자 이상 입력해 주세요.",
    ) : ParcelException(HttpStatus.BAD_REQUEST, message)

    class InvalidClaimQr(
        message: String = "만료되었거나 유효하지 않은 수령 QR입니다. 앱에서 새 QR을 보여 주세요.",
    ) : ParcelException(HttpStatus.BAD_REQUEST, message)

    class InvalidStatus(
        message: String = "잘못된 택배 상태 변경 요청입니다.",
    ) : ParcelException(HttpStatus.CONFLICT, message)
}
