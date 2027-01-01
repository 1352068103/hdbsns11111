package com.example.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ClipboardEntry(
    val id: String,
    val text: String,
    val timestampMs: Long,
    val isPinned: Boolean = false,
)

/**
 * Local-only persistent clipboard history shared between the in-app keyboard
 * and the system InputMethodService. Never uploads or reads clipboard in the background;
 * only syncs when explicitly invoked during active typing or user actions.
 */
class ClipboardHistoryStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _entries = MutableStateFlow(loadFromPrefs())
    val entries: StateFlow<List<ClipboardEntry>> = _entries.asStateFlow()

    fun reloadFromDisk() {
        _entries.value = loadFromPrefs()
    }

    fun getSnapshot(): List<ClipboardEntry> = _entries.value

    /**
     * Reads current plain text from Android's ClipboardManager (if any) and captures it
     * into history. Returns the current clipboard text or null if empty.
     */
    fun syncFromSystemClipboard(skipIfEmpty: Boolean = true): String? {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return null
        if (clip.itemCount <= 0) return null
        val text = runCatching {
            clip.getItemAt(0).coerceToText(appContext)?.toString()
        }.getOrNull()
        if (text.isNullOrBlank()) {
            return if (skipIfEmpty) null else text
        }
        capture(text)
        return text
    }

    fun writeToSystemClipboard(text: String, recordInHistory: Boolean = true) {
        if (text.isEmpty()) return
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        runCatching {
            cm?.setPrimaryClip(ClipData.newPlainText("智键输入法", text))
        }
        if (recordInHistory && text.isNotBlank()) {
            capture(text)
        }
    }

    fun capture(rawText: String) {
        val text = rawText.trim('\u0000')
        if (text.isBlank()) return
        val bounded = if (text.length > MAX_ENTRY_LENGTH) text.take(MAX_ENTRY_LENGTH) else text
        val current = _entries.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.text == bounded }
        val wasPinned = if (existingIdx >= 0) current.removeAt(existingIdx).isPinned else false
        current.add(
            0,
            ClipboardEntry(
                id = UUID.randomUUID().toString(),
                text = bounded,
                timestampMs = System.currentTimeMillis(),
                isPinned = wasPinned,
            ),
        )
        val sortedAndTrimmed = normalize(current)
        persist(sortedAndTrimmed)
    }

    fun togglePin(id: String) {
        val updated = _entries.value.map { entry ->
            if (entry.id == id) entry.copy(isPinned = !entry.isPinned) else entry
        }
        persist(normalize(updated))
    }

    fun delete(id: String) {
        val updated = _entries.value.filterNot { it.id == id }
        persist(updated)
    }

    fun clearUnpinned() {
        val updated = _entries.value.filter { it.isPinned }
        persist(updated)
    }

    private fun normalize(list: List<ClipboardEntry>): List<ClipboardEntry> {
        val pinned = list.filter { it.isPinned }.sortedByDescending { it.timestampMs }
        val unpinned = list.filterNot { it.isPinned }
            .sortedByDescending { it.timestampMs }
            .take((MAX_ENTRIES - pinned.size).coerceAtLeast(0))
        return pinned + unpinned
    }

    private fun persist(list: List<ClipboardEntry>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("ts", item.timestampMs)
                    put("pinned", item.isPinned)
                },
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
        _entries.value = list
    }

    private fun loadFromPrefs(): List<ClipboardEntry> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val text = obj.optString("text", "")
                    if (text.isNotBlank()) {
                        add(
                            ClipboardEntry(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                text = text,
                                timestampMs = obj.optLong("ts", 0L),
                                isPinned = obj.optBoolean("pinned", false),
                            ),
                        )
                    }
                }
            }.let { normalize(it) }
        }.getOrElse { emptyList() }
    }

    companion object {
        private const val PREFS_NAME = "zhijian_clipboard_history"
        private const val KEY_ITEMS = "items_json"
        private const val MAX_ENTRIES = 25
        private const val MAX_ENTRY_LENGTH = 2000
    }
}
