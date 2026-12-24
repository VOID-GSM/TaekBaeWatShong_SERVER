package com.example.taekbaewatshongserver.domain.chat.service

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.core.io.DefaultResourceLoader
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BannedWordMatcherTest {

    private val matcher = BannedWordMatcher.parse(
        listOf(
            "# 주석",
            "시발",
            "ㅅㅂ",
            "미친놈",
            "fuck",
            "",
            "!시발점",
        ),
    )

    // 실제 배포 목록으로도 정상 문장이 걸리지 않는지 본다.
    private val defaultMatcher = DefaultResourceLoader().getResource("classpath:chat/banned-words.txt").inputStream
        .bufferedReader().use { BannedWordMatcher.parse(it.readLines()) }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "시발",
            "아 시발 진짜",
            "시 발",
            "시  발",
            "시1발",
            "시.발",
            "시~발!!",
            "ㅅㅂ",
            "ㅅ ㅂ",
            "ㅅ.ㅂ",
            "미친 놈",
            "미친놈아",
            "FUCK",
            "f u c k",
            "Ｆｕｃｋ",
        ],
    )
    fun `금칙어와 공백·특수문자·숫자를 끼운 우회를 걸러낸다`(text: String) {
        assertTrue(matcher.containsBannedWord(text), text)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "택배 어디에 두셨나요?",
            "오늘 4시 발송됐다고 나와요",
            "2시 발표 끝나고 찾으러 갈게요",
            "3시 바로 갈게요",
            "시발점에서 다시 생각해 보면",
            "보존 나중에 할게요",
            "미친 듯이 바빴어요",
        ],
    )
    fun `정상 문장은 걸지 않는다`(text: String) {
        assertFalse(matcher.containsBannedWord(text), text)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "택배 어디에 두셨나요?",
            "오늘 4시 발송됐다고 나와요",
            "2시 발표 끝나고 찾으러 갈게요",
            "1시 발급받은 QR이 안 돼요",
            "3시 바로 갈게요",
            "시발점부터 다시 확인해 주세요",
            "전염병 때문에 학교가 쉬나요?",
            "보존 나중에 할게요",
            "엄마를 졸라서 샀어요",
            "불이 꺼져 있어요",
            "class 시간에 받으러 갈게요",
            "Thank you so much!",
            "다시발송해주세요",
            "다시발급해주세요",
            "4시발송 됐어요",
            "다시빨리 보내주세요",
            "4시빨리 갈게요",
            "질병신고 하려고요",
            "Fukuoka에서 보낸 택배예요",
        ],
    )
    fun `기본 목록으로도 정상 문장은 걸지 않는다`(text: String) {
        assertFalse(defaultMatcher.containsBannedWord(text), text)
    }

    @ParameterizedTest
    @ValueSource(strings = ["씨발", "시 발", "개새끼야", "병신", "ㅂ ㅅ", "존나 늦네", "Shit"])
    fun `기본 목록은 흔한 욕설을 걸러낸다`(text: String) {
        assertTrue(defaultMatcher.containsBannedWord(text), text)
    }

    @Test
    fun `허용어 안의 일치는 무시하지만 같은 문장의 다른 금칙어는 건다`() {
        assertFalse(matcher.containsBannedWord("시발점"))
        assertTrue(matcher.containsBannedWord("시발점에서 시발"))
    }

    @Test
    fun `가리면 걸린 부분만 원문 기준으로 별표가 된다`() {
        assertEquals("아 ** 진짜", matcher.mask("아 시발 진짜"))
        assertEquals("* * 늦네", matcher.mask("ㅅ ㅂ 늦네"))
        assertEquals("***요", matcher.mask("시1발요"))
        assertEquals("시발점은 그대로", matcher.mask("시발점은 그대로"))
        assertEquals("택배 어디 있나요", matcher.mask("택배 어디 있나요"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["ㅅㅅㅂㅂ", "씨씨발발", "시시발발 택배", "ㅅ ㅅㅂ ㅂ"])
    fun `가린 결과를 다시 검사해도 걸리지 않는다`(text: String) {
        assertTrue(defaultMatcher.containsBannedWord(text), text)

        val masked = defaultMatcher.mask(text)

        assertFalse(defaultMatcher.containsBannedWord(masked), masked)
    }

    @Test
    fun `글자가 없는 줄과 빈 허용어는 목록에서 뺀다`() {
        val parsed = BannedWordMatcher.parse(listOf("123", "!!", "!", "  시발  "))

        assertEquals(1, parsed.size)
        assertFalse(parsed.containsBannedWord("12345"))
        assertTrue(parsed.containsBannedWord("시발"))
    }
}
