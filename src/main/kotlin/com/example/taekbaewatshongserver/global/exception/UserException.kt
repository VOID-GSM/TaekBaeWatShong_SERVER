package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus

sealed class UserException(
    val status: HttpStatus,
    message: String,
) : RuntimeException(message) {

    class NotFound(
        message: String = "사용자를 찾을 수 없습니다.",
    ) : UserException(HttpStatus.NOT_FOUND, message)

    class LastAdmin(
        message: String = "마지막 관리자는 탈퇴할 수 없습니다. 다른 관리자를 먼저 등록해주세요.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class InviteCodeIssuer(
        message: String = "초대 코드를 발급하는 첫 관리자 계정은 탈퇴할 수 없습니다.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class SelfDeactivation(
        message: String = "자기 자신의 계정은 비활성화할 수 없습니다.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class AdminDeactivation(
        message: String = "관리자 계정은 이 기능으로 비활성화할 수 없습니다.",
    ) : UserException(HttpStatus.CONFLICT, message)

    class HasArrivedParcel(
        message: String = "도착했지만 아직 찾아가지 않은 택배가 있습니다. 택배를 수령한 뒤 탈퇴해주세요.",
    ) : UserException(HttpStatus.CONFLICT, message)
}
