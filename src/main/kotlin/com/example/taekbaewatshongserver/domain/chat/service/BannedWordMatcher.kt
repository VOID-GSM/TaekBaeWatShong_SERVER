package com.example.taekbaewatshongserver.domain.chat.service

import java.text.Normalizer

/**
 * 금칙어 목록으로 문장을 검사한다.
 *
 * 공백·특수문자·숫자를 끼워 넣는 우회("시 발", "시1발", "ㅅ.ㅂ")를 막기 위해 글자(한글·자모·영문 등)만 남겨 붙인 뒤 비교한다.
 *
 * 붙이면 띄어 쓴 단어끼리 이어져 정상 문장이 걸릴 수 있다("4시 발송" → "시발송"). 그래서 공백을 넘는 일치는
 * 걸친 단어를 처음부터 끝까지 다 덮을 때만 인정한다("시 발", "미친 놈"은 걸리고 "4시 발송"은 안 걸린다).
 * 한 단어 안에서 걸리는 정상 표현("시발점", "전염병")은 허용어로 빼며, 허용어에 완전히 들어가는 일치는 무시한다.
 *
 * 목록 형식: 한 줄에 단어 하나. `#`으로 시작하면 주석, `!`로 시작하면 허용어다.
 */
class BannedWordMatcher private constructor(
    private val bannedWords: List<String>,
    private val allowedWords: List<String>,
) {
    val size: Int
        get() = bannedWords.size

    fun containsBannedWord(text: String): Boolean = findMatches(Normalized.of(text)).isNotEmpty()

    /**
     * 걸린 부분을 원문 기준으로 `*`로 가린다. 단어 사이에 끼운 공백·특수문자도 함께 가린다.
     *
     * `*`는 글자가 아니라 다음 검사 때 빠지므로, 가린 부분의 앞뒤가 붙어 다시 걸릴 수 있다("ㅅㅅㅂㅂ" → "ㅅ**ㅂ" → "ㅅㅂ").
     * 그래서 더 걸리지 않을 때까지 반복한다. 한 번 돌 때마다 글자가 하나 이상 `*`로 바뀌므로 반드시 끝난다.
     */
    fun mask(text: String): String {
        var masked = text
        while (true) {
            val next = maskOnce(masked)
            if (next == masked) return masked
            masked = next
        }
    }

    private fun maskOnce(text: String): String {
        val normalized = Normalized.of(text)
        val matches = findMatches(normalized)
        if (matches.isEmpty()) return text

        val chars = text.toCharArray()
        matches.forEach { range ->
            val from = normalized.originalIndex[range.first]
            val to = normalized.originalIndex[range.last]
            for (i in from..to) {
                if (!chars[i].isWhitespace()) chars[i] = MASK
            }
        }
        return String(chars)
    }

    private fun findMatches(normalized: Normalized): List<IntRange> {
        val value = normalized.value
        if (value.isEmpty()) return emptyList()
        val allowedRanges = allowedWords.flatMap { occurrencesOf(it, value) }
        return bannedWords
            .flatMap { occurrencesOf(it, value) }
            .filter { normalized.coversWholeTokensIfSpanning(it) }
            .filterNot { match -> allowedRanges.any { it.first <= match.first && match.last <= it.last } }
    }

    private fun occurrencesOf(word: String, value: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var index = value.indexOf(word)
        while (index >= 0) {
            ranges += index until index + word.length
            index = value.indexOf(word, index + 1)
        }
        return ranges
    }

    /**
     * 글자만 남겨 소문자로 바꾼 문자열과, 그 각 글자가 원문 몇 번째 문자에서 왔는지, 공백으로 나눈 몇 번째 단어인지.
     * 전각 영문·호환 자모는 NFKC로 맞춘다. 목록 단어도 같은 규칙으로 바꾸므로 양쪽이 같은 형태가 된다.
     */
    private class Normalized(val value: String, val originalIndex: IntArray, private val token: IntArray) {

        fun coversWholeTokensIfSpanning(range: IntRange): Boolean {
            if (token[range.first] == token[range.last]) return true
            val startsToken = range.first == 0 || token[range.first - 1] != token[range.first]
            val endsToken = range.last == value.lastIndex || token[range.last + 1] != token[range.last]
            return startsToken && endsToken
        }

        companion object {
            fun of(text: String): Normalized {
                val builder = StringBuilder(text.length)
                val indexes = ArrayList<Int>(text.length)
                val tokens = ArrayList<Int>(text.length)
                var currentToken = 0
                var sawSpace = false
                text.forEachIndexed { i, c ->
                    if (c.isWhitespace()) {
                        sawSpace = true
                        return@forEachIndexed
                    }
                    Normalizer.normalize(c.toString(), Normalizer.Form.NFKC).forEach { n ->
                        if (Character.isLetter(n)) {
                            if (sawSpace && builder.isNotEmpty()) currentToken++
                            sawSpace = false
                            builder.append(n.lowercaseChar())
                            indexes += i
                            tokens += currentToken
                        }
                    }
                }
                return Normalized(builder.toString(), indexes.toIntArray(), tokens.toIntArray())
            }
        }
    }

    companion object {
        private const val MASK = '*'
        private const val COMMENT_PREFIX = "#"
        private const val ALLOW_PREFIX = "!"

        fun parse(lines: List<String>): BannedWordMatcher {
            val entries = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(COMMENT_PREFIX) }
            val (allowed, banned) = entries.partition { it.startsWith(ALLOW_PREFIX) }
            return BannedWordMatcher(
                bannedWords = banned.normalizedWords(),
                allowedWords = allowed.map { it.removePrefix(ALLOW_PREFIX) }.normalizedWords(),
            )
        }

        // 글자가 하나도 없는 줄("123", "!!")은 모든 문장에 걸리거나 아무것도 못 거르므로 버린다.
        private fun List<String>.normalizedWords(): List<String> = map { Normalized.of(it).value }.filter { it.isNotEmpty() }.distinct()
    }
}
