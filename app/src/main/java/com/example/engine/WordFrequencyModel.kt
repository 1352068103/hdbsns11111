package com.example.engine

/**
 * Usage count and monotonic sequence timestamp for a candidate word under a normalized Pinyin key.
 */
data class WordFreqEntry(
    val count: Int,
    val lastUsedSeq: Long,
) {
    val isSuppressed: Boolean get() = count == SUPPRESSED_COUNT

    companion object {
        const val SUPPRESSED_COUNT = -1
    }
}

/**
 * Normalized pinyin key -> (candidate word -> usage stats).
 */
typealias WordFrequencyTable = Map<String, Map<String, WordFreqEntry>>

/**
 * Flat UI-friendly item for displaying and managing locally learned word frequencies.
 */
data class LearnedWordStat(
    val pinyinKey: String,
    val word: String,
    val count: Int,
    val lastUsedSeq: Long,
    val isBuzzword: Boolean = false,
) {
    val isSuppressed: Boolean get() = count == WordFreqEntry.SUPPRESSED_COUNT
}
