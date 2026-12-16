package com.example.taekbaewatshongserver.global.exception

import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MaxUploadSizeExceededException

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleMethodArgumentNotValidException(e: MethodArgumentNotValidException): ResponseEntity<Map<String, String>> {
        val message = e.bindingResult.fieldErrors.firstOrNull()?.defaultMessage ?: "요청 값이 올바르지 않습니다."
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(mapOf("message" to message))
    }

    @ExceptionHandler(ParcelException::class)
    fun handleParcelException(e: ParcelException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(DriverException::class)
    fun handleDriverException(e: DriverException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(ReportException::class)
    fun handleReportException(e: ReportException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(NotificationException::class)
    fun handleNotificationException(e: NotificationException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(ChatException::class)
    fun handleChatException(e: ChatException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(ChatbotException::class)
    fun handleChatbotException(e: ChatbotException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(AdminInviteCodeException::class)
    fun handleAdminInviteCodeException(e: AdminInviteCodeException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(RefreshTokenException::class)
    fun handleRefreshTokenException(e: RefreshTokenException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    @ExceptionHandler(UserException::class)
    fun handleUserException(e: UserException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    // 사진 조회는 Accept: image/jpeg로 들어올 수 있다. JSON으로 고정하지 않으면 오류 본문 협상에 실패해 500이 된다.
    @ExceptionHandler(KioskException::class)
    fun handleKioskException(e: KioskException): ResponseEntity<Map<String, String>> = ResponseEntity.status(e.status)
        .contentType(MediaType.APPLICATION_JSON)
        .body(mapOf("message" to (e.message ?: "알 수 없는 오류가 발생했습니다.")))

    // 전역 multipart 상한(application.yml)을 넘으면 컨트롤러 호출 전에 발생한다. 상한을 바꾸면 이 문구도 함께 바꾼다.
    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun handleMaxUploadSizeExceededException(e: MaxUploadSizeExceededException): ResponseEntity<Map<String, String>> = ResponseEntity
        .status(HttpStatus.PAYLOAD_TOO_LARGE)
        .body(mapOf("message" to "파일 크기는 2MB 이하여야 합니다."))
}
