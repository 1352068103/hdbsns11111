package com.example.engine

/**
 * Shared swipe-up punctuation mapping and auto-pairing rules for brackets & quotes.
 */
object KeySwipeSymbols {
    private val chineseMap: Map<String, String> = mapOf(
        "q" to "！",
        "w" to "？",
        "e" to "“”",
        "r" to "‘’",
        "t" to "（）",
        "y" to "%",
        "u" to "~",
        "i" to "：",
        "o" to "；",
        "p" to "、",
        "a" to "@",
        "s" to "#",
        "d" to "……",
        "f" to "——",
        "g" to "&",
        "h" to "*",
        "j" to "+",
        "k" to "-",
        "l" to "=",
        "z" to "[]",
        "x" to "♡",
        "c" to "【】",
        "v" to "_",
        "b" to "，",
        "n" to "。",
        "m" to "/",
    )

    private val englishMap: Map<String, String> = mapOf(
        "q" to "!",
        "w" to "?",
        "e" to "\"\"",
        "r" to "''",
        "t" to "()",
        "y" to "{}",
        "u" to "~",
        "i" to ":",
        "o" to ";",
        "p" to "\\",
        "a" to "@",
        "s" to "#",
        "d" to "...",
        "f" to "_",
        "g" to "&",
        "h" to "*",
        "j" to "+",
        "k" to "-",
        "l" to "=",
        "z" to "%",
        "x" to "$",
        "c" to "[]",
        "v" to "|",
        "b" to ",",
        "n" to ".",
        "m" to "/",
    )

    /**
     * Any single opening/closing bracket or quote (or pre-paired button label) expands to the
     * full pair with cursor offset back by 1 so the user can type right inside immediately.
     */
    private val autoPairMap: Map<String, Pair<String, Int>> = mapOf(
        "“" to ("“”" to 1),
        "”" to ("“”" to 1),
        "“”" to ("“”" to 1),
        "‘" to ("‘’" to 1),
        "’" to ("‘’" to 1),
        "‘’" to ("‘’" to 1),
        "\"" to ("\"\"" to 1),
        "\"\"" to ("\"\"" to 1),
        "'" to ("''" to 1),
        "''" to ("''" to 1),
        "（" to ("（）" to 1),
        "）" to ("（）" to 1),
        "（）" to ("（）" to 1),
        "(" to ("()" to 1),
        ")" to ("()" to 1),
        "()" to ("()" to 1),
        "【" to ("【】" to 1),
        "】" to ("【】" to 1),
        "【】" to ("【】" to 1),
        "[" to ("[]" to 1),
        "]" to ("[]" to 1),
        "[]" to ("[]" to 1),
        "「" to ("「」" to 1),
        "」" to ("「」" to 1),
        "「」" to ("「」" to 1),
        "{" to ("{}" to 1),
        "}" to ("{}" to 1),
        "{}" to ("{}" to 1),
    )

    fun forKey(key: String, isChinese: Boolean): String? {
        val lower = key.lowercase()
        return if (isChinese) chineseMap[lower] else englishMap[lower]
    }

    /**
     * Returns `(pairedText, cursorBackOffset)` if [input] is a bracket or quote, or null otherwise.
     */
    fun resolveAutoPair(input: String): Pair<String, Int>? = autoPairMap[input]
}
