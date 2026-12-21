package com.example.taekbaewatshongserver.domain.kiosk.controller

import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertCreateResult
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertListResponse
import com.example.taekbaewatshongserver.domain.kiosk.dto.response.KioskAlertResponse
import com.example.taekbaewatshongserver.domain.kiosk.service.KioskAlertService
import com.example.taekbaewatshongserver.global.exception.GlobalExceptionHandler
import com.example.taekbaewatshongserver.global.exception.KioskException
import com.fasterxml.jackson.databind.SerializationFeature
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.BDDMockito.given
import org.mockito.BDDMockito.willThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.http.MediaType
import org.springframework.http.converter.ByteArrayHttpMessageConverter
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.mock.web.MockMultipartFile
import org.springframework.mock.web.MockPart
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDateTime
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// 필터 체인(토큰 없음 302, 권한 거부 403)과 실제 multipart 크기 상한은 SecurityConfigTest·KioskAlertHttpIntegrationTest에서 본다.
// 여기서는 multipart 파라미터 전달, 상태 코드, 오류 문구, 응답 필드·헤더와 권한 선언만 확인한다.
class KioskAlertControllerTest {

    private val kioskAlertService: KioskAlertService = mock(KioskAlertService::class.java)
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(KioskAlertController(kioskAlertService))
        .setControllerAdvice(GlobalExceptionHandler())
        // 실제 서버처럼 사진 바이트와 JSON(날짜는 문자열)을 모두 쓸 수 있게 맞춘다.
        .setMessageConverters(
            ByteArrayHttpMessageConverter(),
            MappingJackson2HttpMessageConverter(
                Jackson2ObjectMapperBuilder.json().featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build(),
            ),
        )
        .build()

    private val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
    private val occurredAt = "2026-12-16T14:30:00"

    private fun upload(image: MockMultipartFile? = MockMultipartFile("image", "alert.jpg", "image/jpeg", jpegBytes)): ResultActions {
        val request = multipart("/parcel/kiosk/alerts")
        image?.let { request.file(it) }
        return mockMvc.perform(request.param("occurredAt", occurredAt))
    }

    @Test
    fun `업로드는 키오스크와 학생생활안전부 관리자에게, 조회는 학생생활안전부 관리자에게만 열려 있고 principal을 받지 않는다`() {
        val endpoints = KioskAlertController::class.java.declaredMethods
            .filter { AnnotatedElementUtils.hasAnnotation(it, RequestMapping::class.java) }

        assertEquals(3, endpoints.size)
        endpoints.forEach { method ->
            val expected = if (method.name == "createAlert") "hasAnyAuthority('ADMIN_KIOSK', 'ADMIN_STAFF')" else "hasAuthority('ADMIN_STAFF')"
            assertEquals(expected, method.getAnnotation(PreAuthorize::class.java)?.value, method.name)
            assertTrue(
                method.parameters.none { it.isAnnotationPresent(AuthenticationPrincipal::class.java) },
                "${method.name}에 @AuthenticationPrincipal이 있다",
            )
        }
    }

    @Test
    fun `사진 조회는 produces를 지정하지 않는다`() {
        val mapping = AnnotatedElementUtils.findMergedAnnotation(
            KioskAlertController::class.java.getDeclaredMethod("getAlertImage", Long::class.javaPrimitiveType),
            RequestMapping::class.java,
        )

        assertEquals(0, mapping?.produces?.size)
    }

    @Test
    fun `업로드는 201과 기록 ID를 주고 사진 파트와 촬영 시각을 그대로 서비스에 넘긴다`() {
        val imageCaptor = ArgumentCaptor.forClass(MultipartFile::class.java)
        given(kioskAlertService.createAlert(imageCaptor.capture(), eq(occurredAt), isNull()))
            .willReturn(KioskAlertCreateResult(KioskAlertCreateResponse(id = 1L), created = true))

        upload()
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(1))
            .andExpect(jsonPath("$.*", hasSize<Any>(1)))

        val image = imageCaptor.value
        assertEquals("image", image.name)
        assertContentEquals(jpegBytes, image.bytes)
    }

    @Test
    fun `사건 ID를 보내면 서비스에 그대로 넘기고, 이미 저장된 기록이면 200으로 같은 ID를 준다`() {
        given(kioskAlertService.createAlert(any(), eq(occurredAt), eq("event-1")))
            .willReturn(KioskAlertCreateResult(KioskAlertCreateResponse(id = 3L), created = false))

        mockMvc.perform(
            multipart("/parcel/kiosk/alerts")
                .file(MockMultipartFile("image", "alert.jpg", "image/jpeg", jpegBytes))
                .param("occurredAt", occurredAt)
                .param("eventId", "event-1"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(3))
            .andExpect(jsonPath("$.*", hasSize<Any>(1)))
    }

    @Test
    fun `촬영 시각을 multipart 텍스트 파트로 보내도 읽는다`() {
        val occurredAtCaptor = ArgumentCaptor.forClass(String::class.java)
        given(kioskAlertService.createAlert(any(), occurredAtCaptor.capture(), isNull()))
            .willReturn(KioskAlertCreateResult(KioskAlertCreateResponse(id = 2L), created = true))

        mockMvc.perform(
            multipart("/parcel/kiosk/alerts")
                .file(MockMultipartFile("image", "alert.jpg", "application/octet-stream", jpegBytes))
                .part(MockPart("occurredAt", occurredAt.toByteArray())),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(2))

        assertEquals(occurredAt, occurredAtCaptor.value)
    }

    @Test
    fun `사진과 촬영 시각이 모두 없어도 Spring 기본 400이 아니라 서비스의 한국어 400이 나온다`() {
        given(kioskAlertService.createAlert(null, null, null))
            .willThrow(KioskException.InvalidImage("사진 파일(image)을 첨부해 주세요."))

        mockMvc.perform(multipart("/parcel/kiosk/alerts"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("사진 파일(image)을 첨부해 주세요."))

        verify(kioskAlertService).createAlert(null, null, null)
    }

    @Test
    fun `서비스 검증 실패는 각 상태 코드와 message로 응답한다`() {
        val cases = listOf(
            KioskException.InvalidImage() to (400 to "JPEG 형식의 사진만 올릴 수 있습니다."),
            KioskException.InvalidOccurredAt("촬영 시각(occurredAt)을 입력해 주세요.") to (400 to "촬영 시각(occurredAt)을 입력해 주세요."),
            KioskException.InvalidOccurredAt() to (400 to "촬영 시각(occurredAt) 형식이 올바르지 않습니다. 예: 2026-12-16T14:30:00"),
            KioskException.InvalidOccurredAt("촬영 시각(occurredAt)이 서버 시각보다 미래입니다.") to
                (400 to "촬영 시각(occurredAt)이 서버 시각보다 미래입니다."),
            KioskException.InvalidOccurredAt("촬영 시각(occurredAt)이 보관 기간(7일)보다 오래되었습니다.") to
                (400 to "촬영 시각(occurredAt)이 보관 기간(7일)보다 오래되었습니다."),
            KioskException.InvalidEventId() to (400 to "사건 ID(eventId)는 64자 이하여야 합니다."),
            KioskException.ImageTooLarge() to (413 to "파일 크기는 2MB 이하여야 합니다."),
        )

        cases.forEach { (exception, expected) ->
            // 앞 반복에서 던지도록 설정한 mock을 다시 부르지 않도록 willThrow().given() 형태로 바꾼다.
            willThrow(exception).given(kioskAlertService).createAlert(any(), any(), any())

            upload()
                .andExpect(status().`is`(expected.first))
                .andExpect(jsonPath("$.message").value(expected.second))
        }
    }

    @Test
    fun `multipart 상한 초과는 413과 message로 응답한다`() {
        given(kioskAlertService.createAlert(any(), any(), any()))
            .willThrow(MaxUploadSizeExceededException(2_097_152L))

        upload()
            .andExpect(status().isPayloadTooLarge)
            .andExpect(jsonPath("$.message").value("파일 크기는 2MB 이하여야 합니다."))
    }

    // 실제 파싱 실패 경로는 KioskAlertHttpIntegrationTest(CI)에서 확인한다. 여기서는 핸들러 매핑만 본다.
    @Test
    fun `multipart 파싱 실패는 500이 아니라 400과 message로 응답한다`() {
        given(kioskAlertService.createAlert(any(), any()))
            .willThrow(MultipartException("Failed to parse multipart servlet request"))

        upload()
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("multipart 요청 형식이 올바르지 않습니다."))
    }

    @Test
    fun `multipart가 아닌 업로드 요청은 415이고 서비스를 부르지 않는다`() {
        mockMvc.perform(
            post("/parcel/kiosk/alerts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"occurredAt":"$occurredAt"}"""),
        )
            .andExpect(status().isUnsupportedMediaType)

        verifyNoInteractions(kioskAlertService)
    }

    @Test
    fun `목록은 alerts로 감싸고 날짜를 문자열로 준다`() {
        given(kioskAlertService.getAlerts()).willReturn(
            KioskAlertListResponse(
                alerts = listOf(
                    KioskAlertResponse(
                        id = 3L,
                        occurredAt = LocalDateTime.of(2026, 12, 16, 14, 30, 0),
                        createdAt = LocalDateTime.of(2026, 12, 16, 14, 30, 2, 123_456_000),
                    ),
                    KioskAlertResponse(
                        id = 2L,
                        occurredAt = LocalDateTime.of(2026, 12, 15, 9, 0, 0),
                        createdAt = LocalDateTime.of(2026, 12, 15, 9, 0, 1),
                    ),
                ),
            ),
        )

        mockMvc.perform(get("/parcel/kiosk/alerts"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.alerts", hasSize<Any>(2)))
            .andExpect(jsonPath("$.alerts[0].id").value(3))
            .andExpect(jsonPath("$.alerts[0].occurredAt").value("2026-12-16T14:30:00"))
            .andExpect(jsonPath("$.alerts[0].createdAt").value("2026-12-16T14:30:02.123456"))
            .andExpect(jsonPath("$.alerts[0].*", hasSize<Any>(3)))
            .andExpect(jsonPath("$.alerts[1].id").value(2))
    }

    @Test
    fun `기록이 없으면 빈 alerts를 준다`() {
        given(kioskAlertService.getAlerts()).willReturn(KioskAlertListResponse(alerts = emptyList()))

        mockMvc.perform(get("/parcel/kiosk/alerts"))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"alerts":[]}""", true))
    }

    @Test
    fun `사진은 JPEG 바이트 그대로 캐시 금지 헤더와 함께 준다`() {
        given(kioskAlertService.getAlertImage(1L)).willReturn(jpegBytes)

        mockMvc.perform(get("/parcel/kiosk/alerts/1/image"))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.IMAGE_JPEG))
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Cache-Control", containsString("private")))
            .andExpect(content().bytes(jpegBytes))
    }

    @Test
    fun `없는 사진은 JSON message로 404를 준다`() {
        given(kioskAlertService.getAlertImage(9L)).willThrow(KioskException.NotFound())

        mockMvc.perform(get("/parcel/kiosk/alerts/9/image"))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.message").value("존재하지 않거나 보관 기간이 지난 기록입니다."))
    }

    // Swagger UI는 이 엔드포인트에 Accept: image/jpeg만 보낸다. 오류 본문이 협상에 실패해 500이 되면 안 된다.
    @Test
    fun `Accept가 image jpeg뿐이어도 없는 사진은 JSON message로 404를 준다`() {
        given(kioskAlertService.getAlertImage(9L)).willThrow(KioskException.NotFound())

        mockMvc.perform(get("/parcel/kiosk/alerts/9/image").accept(MediaType.IMAGE_JPEG))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.message").value("존재하지 않거나 보관 기간이 지난 기록입니다."))
    }

    @Test
    fun `사진 조회의 기록 ID가 숫자가 아니면 400이고 서비스를 부르지 않는다`() {
        mockMvc.perform(get("/parcel/kiosk/alerts/abc/image"))
            .andExpect(status().isBadRequest)

        verifyNoInteractions(kioskAlertService)
    }
}
