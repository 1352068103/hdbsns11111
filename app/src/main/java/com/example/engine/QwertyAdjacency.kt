package com.example.engine

import kotlin.math.abs
import kotlin.math.min

/**
 * Physical QWERTY key layout coordinates and neighbor map for fast-typing fat-finger
 * typo weighting. Substitutions between adjacent keys receive a much lower penalty
 * than distant keys.
 */
object QwertyAdjacency {
    private val keyCoords: Map<Char, Pair<Float, Float>> = buildMap {
        val row0 = "qwertyuiop"
        val row1 = "asdfghjkl"
        val row2 = "zxcvbnm"
        row0.forEachIndexed { i, c -> put(c, i.toFloat() to 0f) }
        row1.forEachIndexed { i, c -> put(c, (i + 0.35f) to 1f) }
        row2.forEachIndexed { i, c -> put(c, (i + 0.9f) to 2f) }
    }

    private val t9DigitMap: Map<Char, String> = mapOf(
        '2' to "abc",
        '3' to "def",
        '4' to "ghi",
        '5' to "jkl",
        '6' to "mno",
        '7' to "pqrs",
        '8' to "tuv",
        '9' to "wxyz",
    )

    val charToT9Digit: Map<Char, Char> = buildMap {
        t9DigitMap.forEach { (digit, letters) ->
            letters.forEach { c -> put(c, digit) }
        }
    }

    fun isAdjacent(a: Char, b: Char): Boolean {
        val ca = keyCoords[a.lowercaseChar()] ?: return false
        val cb = keyCoords[b.lowercaseChar()] ?: return false
        val dx = abs(ca.first - cb.first)
        val dy = abs(ca.second - cb.second)
        return dx <= 1.35f && dy <= 1.1f && (a.lowercaseChar() != b.lowercaseChar())
    }

    fun substitutionCost(a: Char, b: Char): Float {
        val la = a.lowercaseChar()
        val lb = b.lowercaseChar()
        if (la == lb) return 0f
        if (isAdjacent(la, lb)) return 0.45f
        // Slight relaxation for common vowel confusion during rapid thumb typing
        val vowels = setOf('a', 'e', 'i', 'o', 'u')
        if (la in vowels && lb in vowels) return 0.85f
        return 1.25f
    }

    fun toT9Digits(text: String): String = buildString(text.length) {
        for (c in text.lowercase()) {
            charToT9Digit[c]?.let { append(it) }
        }
    }

    /**
     * Weighted Damerau-Levenshtein distance that rewards:
     * - adjacent fat-finger key substitutions (0.45)
     * - adjacent key transpositions like "jintain" -> "jintian" (0.40)
     * - accidental double taps like "niihao" -> "nihao" (0.35)
     * - skipped letters during fast typing (0.78)
     */
    fun weightedDistance(input: String, target: String, maxAllowed: Float = 2.6f): Float {
        val s = input.lowercase()
        val t = target.lowercase()
        if (s == t) return 0f
        if (abs(s.length - t.length) > 3) return Float.MAX_VALUE

        val m = s.length
        val n = t.length
        val dp = Array(m + 1) { FloatArray(n + 1) }

        for (i in 0..m) dp[i][0] = i * 0.78f
        for (j in 0..n) dp[0][j] = j * 0.78f

        for (i in 1..m) {
            var rowMin = Float.MAX_VALUE
            for (j in 1..n) {
                val sc = substitutionCost(s[i - 1], t[j - 1])
                val delCost = if (i >= 2 && s[i - 1] == s[i - 2]) 0.35f else 0.78f
                val insCost = 0.78f

                var best = min(
                    min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost),
                    dp[i - 1][j - 1] + sc,
                )

                // Transposition of two adjacent characters (very common when typing fast)
                if (i >= 2 && j >= 2 && s[i - 1] == t[j - 2] && s[i - 2] == t[j - 1]) {
                    best = min(best, dp[i - 2][j - 2] + 0.40f)
                }

                dp[i][j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > maxAllowed) return Float.MAX_VALUE
        }
        return dp[m][n]
    }
}
