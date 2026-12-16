package com.example.taekbaewatshongserver.domain.chatbot.service

import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers

// Mockito 매처는 null을 돌려줘 Kotlin의 non-null 파라미터에 바로 넘기면 NPE가 난다. 제네릭 반환으로 감싸 null 검사를 피한다.

@Suppress("UNCHECKED_CAST")
internal fun <T> anyOf(type: Class<T>): T = ArgumentMatchers.any(type) as T

internal fun <T> eqOf(value: T): T {
    ArgumentMatchers.eq(value)
    return value
}

@Suppress("UNCHECKED_CAST")
internal fun <T> captureOf(captor: ArgumentCaptor<T>): T = captor.capture() as T
