package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.engine.LearnedWordStat
import com.example.engine.PinyinLexicon
import com.example.engine.WordFreqEntry
import com.example.engine.WordFrequencyTable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Local persistent store for user candidate word frequencies ("zhijian_word_freq").
 * Shared between MainViewModel and ZhiJianInputMethodService so learned frequencies
 * stay synced live and survive app/IME restarts.
 */
class WordFrequencyStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Main app and IME may own separate store instances in the same process.
    // A process-wide lock plus a fresh SharedPreferences read prevents stale snapshots
    // from overwriting each other's learned selections.
    private val lock = PROCESS_LOCK
    private var monotonicSeq: Long = 0L
    private var lastLoadedRaw: String? = null

    private val _table = MutableStateFlow<WordFrequencyTable>(emptyMap())
    val table: StateFlow<WordFrequencyTable> = _table.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_FREQ_JSON) {
            reloadIfChanged()
        }
    }

    init {
        reloadFromDisk()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun getSnapshot(): WordFrequencyTable = _table.value

    fun getLearnedStatsSnapshot(): List<LearnedWordStat> {
        val snap = _table.value
        return buildList {
            snap.forEach { (py, words) ->
                words.forEach { (word, entry) ->
                    add(
                        LearnedWordStat(
                            pinyinKey = py,
                            word = word,
                            count = entry.count,
                            lastUsedSeq = entry.lastUsedSeq,
                            isBuzzword = word in PinyinLexicon.buzzwordSet,
                        ),
                    )
                }
            }
        }.sortedWith(
            compareBy<LearnedWordStat> { it.isSuppressed }
                .thenByDescending { it.count }
                .thenByDescending { it.lastUsedSeq }
                .thenBy { it.pinyinKey },
        )
    }

    fun reloadFromDisk() {
        synchronized(lock) {
            val raw = prefs.getString(KEY_FREQ_JSON, null)
            lastLoadedRaw = raw
            val (seq, parsed) = parseJson(raw)
            monotonicSeq = seq
            _table.value = parsed
        }
    }

    /** Refresh this instance before a write so another IME/app store instance's
     * latest update is included in the next snapshot.
     */
    private fun refreshLatestLocked() {
        val raw = prefs.getString(KEY_FREQ_JSON, null)
        if (raw == lastLoadedRaw) return
        val (seq, parsed) = parseJson(raw)
        monotonicSeq = maxOf(monotonicSeq, seq)
        lastLoadedRaw = raw
        _table.value = parsed
    }

    private fun reloadIfChanged() {
        synchronized(lock) {
            val raw = prefs.getString(KEY_FREQ_JSON, null)
            if (raw == lastLoadedRaw) return
            lastLoadedRaw = raw
            val (seq, parsed) = parseJson(raw)
            monotonicSeq = maxOf(monotonicSeq, seq)
            _table.value = parsed
        }
    }

    /**
     * Records a candidate selection under one or more normalized Pinyin keys.
     */
    fun recordSelection(pinyinKeys: Collection<String>, word: String) {
        val cleanWord = word.trim()
        if (cleanWord.isEmpty()) return
        val normalizedKeys = pinyinKeys
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (normalizedKeys.isEmpty()) return

        synchronized(lock) {
            refreshLatestLocked()
            val nextSeq = maxOf(System.currentTimeMillis(), monotonicSeq + 1L)
            monotonicSeq = nextSeq

            val mutable = _table.value.mapValues { (_, inner) -> inner.toMutableMap() }.toMutableMap()
            for (pyKey in normalizedKeys) {
                val wordMap = mutable.getOrPut(pyKey) { mutableMapOf() }
                val prev = wordMap[cleanWord]
                val baseCount = if (prev == null || prev.count < 0) 0 else prev.count
                val nextCount = (baseCount + 1).coerceAtMost(MAX_COUNT_PER_WORD)
                wordMap[cleanWord] = WordFreqEntry(count = nextCount, lastUsedSeq = nextSeq)
            }
            trimIfOversized(mutable)
            commitTableLocked(mutable)
        }
    }

    /**
     * Immediately pins a word to #1 under the given normalized Pinyin keys (`count >= 2`).
     */
    fun pinWord(pinyinKeys: Collection<String>, word: String) {
        val cleanWord = word.trim()
        if (cleanWord.isEmpty()) return
        // Keep apostrophe boundaries exactly as recordSelection does. Explicit
        // syllable boundaries (for example "xi'an") are distinct frequency keys.
        val normalizedKeys = pinyinKeys
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (normalizedKeys.isEmpty()) return

        synchronized(lock) {
            refreshLatestLocked()
            val nextSeq = maxOf(System.currentTimeMillis(), monotonicSeq + 1L)
            monotonicSeq = nextSeq
            val mutable = _table.value.mapValues { (_, inner) -> inner.toMutableMap() }.toMutableMap()
            for (pyKey in normalizedKeys) {
                val wordMap = mutable.getOrPut(pyKey) { mutableMapOf() }
                // Compare against other words only. Including this word in the
                // maximum made an existing tied #1 remain tied after pinning.
                val topOther = wordMap
                    .filterKeys { it != cleanWord }
                    .values
                    .maxOfOrNull { it.count }
                    ?: 0
                val targetCount = maxOf(2, topOther + 1)
                    .coerceAtMost(MAX_COUNT_PER_WORD)
                wordMap[cleanWord] = WordFreqEntry(count = targetCount, lastUsedSeq = nextSeq)
            }
            trimIfOversized(mutable)
            commitTableLocked(mutable)
        }
    }

    /**
     * Suppresses (hides) an unwanted candidate under the given Pinyin keys (`count = -1`).
     */
    fun suppressWord(pinyinKeys: Collection<String>, word: String) {
        val cleanWord = word.trim()
        if (cleanWord.isEmpty()) return
        // Keep apostrophe boundaries exactly as recordSelection does. Explicit
        // syllable boundaries (for example "xi'an") are distinct frequency keys.
        val normalizedKeys = pinyinKeys
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (normalizedKeys.isEmpty()) return

        synchronized(lock) {
            refreshLatestLocked()
            val nextSeq = maxOf(System.currentTimeMillis(), monotonicSeq + 1L)
            monotonicSeq = nextSeq
            val mutable = _table.value.mapValues { (_, inner) -> inner.toMutableMap() }.toMutableMap()
            for (pyKey in normalizedKeys) {
                val wordMap = mutable.getOrPut(pyKey) { mutableMapOf() }
                wordMap[cleanWord] = WordFreqEntry(
                    count = WordFreqEntry.SUPPRESSED_COUNT,
                    lastUsedSeq = nextSeq,
                )
            }
            trimIfOversized(mutable)
            commitTableLocked(mutable)
        }
    }

    fun removeEntry(pinyinKey: String, word: String) {
        val key = pinyinKey.trim().lowercase()
        val cleanWord = word.trim()
        if (key.isEmpty() || cleanWord.isEmpty()) return

        synchronized(lock) {
            refreshLatestLocked()
            val mutable = _table.value.mapValues { (_, inner) -> inner.toMutableMap() }.toMutableMap()
            val inner = mutable[key] ?: return
            if (inner.remove(cleanWord) != null) {
                if (inner.isEmpty()) {
                    mutable.remove(key)
                }
                commitTableLocked(mutable)
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            monotonicSeq = 0L
            lastLoadedRaw = null
            prefs.edit().remove(KEY_FREQ_JSON).apply()
            _table.value = emptyMap()
        }
    }

    private fun commitTableLocked(mutable: Map<String, Map<String, WordFreqEntry>>) {
        val frozen: WordFrequencyTable = mutable.mapValues { (_, v) -> v.toMap() }
        val json = serializeJson(monotonicSeq, frozen)
        lastLoadedRaw = json
        prefs.edit().putString(KEY_FREQ_JSON, json).apply()
        _table.value = frozen
    }

    private fun trimIfOversized(mutable: MutableMap<String, MutableMap<String, WordFreqEntry>>) {
        var total = mutable.values.sumOf { it.size }
        if (total <= MAX_TOTAL_ENTRIES) return

        // Evict lowest-count / oldest entries first so frequently used (>=2) words stay intact
        val ordered = mutableListOf<Triple<String, String, WordFreqEntry>>()
        mutable.forEach { (py, words) ->
            words.forEach { (w, entry) ->
                ordered.add(Triple(py, w, entry))
            }
        }
        ordered.sortWith(
            compareBy<Triple<String, String, WordFreqEntry>> { it.third.count >= 2 || it.third.isSuppressed }
                .thenBy { it.third.count }
                .thenBy { it.third.lastUsedSeq },
        )
        for ((py, w, _) in ordered) {
            if (total <= MAX_TOTAL_ENTRIES) break
            val inner = mutable[py] ?: continue
            if (inner.remove(w) != null) {
                total--
                if (inner.isEmpty()) mutable.remove(py)
            }
        }
    }

    private fun parseJson(raw: String?): Pair<Long, WordFrequencyTable> {
        if (raw.isNullOrBlank()) return 0L to emptyMap()
        return try {
            val root = JSONObject(raw)
            val seq = root.optLong("seq", 0L)
            val entriesObj = root.optJSONObject("entries") ?: return seq to emptyMap()
            val map = HashMap<String, Map<String, WordFreqEntry>>()
            val pyKeys = entriesObj.keys()
            while (pyKeys.hasNext()) {
                val py = pyKeys.next()
                val wordObj = entriesObj.optJSONObject(py) ?: continue
                val inner = HashMap<String, WordFreqEntry>()
                val wKeys = wordObj.keys()
                while (wKeys.hasNext()) {
                    val word = wKeys.next()
                    val stat = wordObj.optJSONObject(word) ?: continue
                    val count = stat.optInt("c", 0)
                    val lastUsed = stat.optLong("t", 0L)
                    if ((count > 0 || count == WordFreqEntry.SUPPRESSED_COUNT) && word.isNotEmpty()) {
                        inner[word] = WordFreqEntry(count = count, lastUsedSeq = lastUsed)
                    }
                }
                if (inner.isNotEmpty()) {
                    map[py] = inner
                }
            }
            seq to map
        } catch (_: Exception) {
            0L to emptyMap()
        }
    }

    private fun serializeJson(seq: Long, table: WordFrequencyTable): String {
        val root = JSONObject()
        root.put("seq", seq)
        val entriesObj = JSONObject()
        for ((py, words) in table) {
            val wordObj = JSONObject()
            for ((w, stat) in words) {
                wordObj.put(
                    w,
                    JSONObject().apply {
                        put("c", stat.count)
                        put("t", stat.lastUsedSeq)
                    },
                )
            }
            entriesObj.put(py, wordObj)
        }
        root.put("entries", entriesObj)
        return root.toString()
    }

    companion object {
        private const val PREFS_NAME = "zhijian_word_freq"
        private const val KEY_FREQ_JSON = "freq_table_v1"
        private val PROCESS_LOCK = Any()
        private const val MAX_TOTAL_ENTRIES = 2500
        private const val MAX_COUNT_PER_WORD = 100000
    }
}
