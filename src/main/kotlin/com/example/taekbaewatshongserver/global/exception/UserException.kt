package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class UserException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class LastAdmin(
        message: String = "마지막 관리자는 탈퇴할 수 없습니다. 다른 관리자를 먼저 등록해주세요.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class InviteCodeIssuer(
        message: String = "초대 코드를 발급하는 첫 관리자 계정은 탈퇴할 수 없습니다.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class HasArrivedParcel(
        message: String = "도착했지만 아직 찾아가지 않은 택배가 있습니다. 택배를 수령한 뒤 탈퇴해주세요.",
    ) : UserException(HttpStatus.CONFLICT, message)
}
