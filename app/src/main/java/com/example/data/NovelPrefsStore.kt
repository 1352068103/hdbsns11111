package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class NovelChapter(
    val id: String,
    val title: String,
    val body: String,
    val updatedAt: Long,
)

data class CharacterShortcut(
    val id: String,
    val label: String,
    val name: String,
)

data class PunctuationShortcut(
    val id: String,
    val label: String,
    val insertText: String,
    /** How many characters back from the end of insertText the cursor should move (e.g. 1 for “”). */
    val cursorBack: Int = 0,
)

data class NovelWorkspaceState(
    val chapters: List<NovelChapter>,
    val activeChapterId: String,
    val characterShortcuts: List<CharacterShortcut>,
    val quickPunctuations: List<PunctuationShortcut>,
    val syncVersion: Long = 0L,
) {
    val activeChapter: NovelChapter
        get() = chapters.firstOrNull { it.id == activeChapterId } ?: chapters.first()
}

/**
 * Local JSON-backed SharedPreferences store for novel chapters, editable character
 * name shortcuts, and customizable quick punctuation keys. Zero database migrations required.
 */
class NovelPrefsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("zhijian_novel", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<NovelWorkspaceState> = _state.asStateFlow()

    fun updateActiveChapter(title: String? = null, body: String? = null) {
        val current = _state.value
        val activeId = current.activeChapter.id
        val updatedChapters = current.chapters.map { ch ->
            if (ch.id == activeId) {
                ch.copy(
                    title = title ?: ch.title,
                    body = body ?: ch.body,
                    updatedAt = System.currentTimeMillis(),
                )
            } else {
                ch
            }
        }
        val next = current.copy(chapters = updatedChapters)
        saveChapters(updatedChapters, next.activeChapterId)
        _state.value = next
    }

    fun appendToActiveChapter(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val current = _state.value
        val active = current.activeChapter
        val nextBody = if (active.body.isBlank()) {
            trimmed
        } else {
            val sep = if (active.body.endsWith("\n")) "\n" else "\n\n"
            active.body + sep + trimmed
        }
        val updatedChapters = current.chapters.map { ch ->
            if (ch.id == active.id) {
                ch.copy(body = nextBody, updatedAt = System.currentTimeMillis())
            } else {
                ch
            }
        }
        val next = current.copy(
            chapters = updatedChapters,
            syncVersion = current.syncVersion + 1L,
        )
        saveChapters(updatedChapters, next.activeChapterId)
        _state.value = next
    }

    fun selectChapter(chapterId: String) {
        val current = _state.value
        if (current.chapters.none { it.id == chapterId }) return
        prefs.edit().putString(KEY_ACTIVE_CHAPTER_ID, chapterId).apply()
        _state.value = current.copy(
            activeChapterId = chapterId,
            syncVersion = current.syncVersion + 1L,
        )
    }

    fun createChapter(title: String = "") {
        val current = _state.value
        val finalTitle = title.trim().ifEmpty { "第${current.chapters.size + 1}章" }
        val created = NovelChapter(
            id = UUID.randomUUID().toString(),
            title = finalTitle,
            body = "",
            updatedAt = System.currentTimeMillis(),
        )
        val nextChapters = current.chapters + created
        saveChapters(nextChapters, created.id)
        _state.value = current.copy(
            chapters = nextChapters,
            activeChapterId = created.id,
            syncVersion = current.syncVersion + 1L,
        )
    }

    fun deleteChapter(chapterId: String) {
        val current = _state.value
        if (current.chapters.size <= 1) {
            val resetChapter = current.activeChapter.copy(
                title = "第一章",
                body = "",
                updatedAt = System.currentTimeMillis(),
            )
            val nextChapters = listOf(resetChapter)
            saveChapters(nextChapters, resetChapter.id)
            _state.value = current.copy(
                chapters = nextChapters,
                activeChapterId = resetChapter.id,
                syncVersion = current.syncVersion + 1L,
            )
            return
        }
        val nextChapters = current.chapters.filterNot { it.id == chapterId }
        val nextActive = if (current.activeChapterId == chapterId) nextChapters.first().id else current.activeChapterId
        saveChapters(nextChapters, nextActive)
        _state.value = current.copy(
            chapters = nextChapters,
            activeChapterId = nextActive,
            syncVersion = current.syncVersion + 1L,
        )
    }

    fun upsertCharacterShortcut(id: String?, label: String, name: String) {
        val cleanLabel = label.trim()
        val cleanName = name.trim()
        if (cleanLabel.isEmpty() && cleanName.isEmpty()) return
        val finalLabel = cleanLabel.ifEmpty { cleanName }
        val current = _state.value
        val list = current.characterShortcuts.toMutableList()
        val existingIdx = if (id != null) list.indexOfFirst { it.id == id } else -1
        if (existingIdx >= 0) {
            list[existingIdx] = list[existingIdx].copy(label = finalLabel, name = cleanName)
        } else {
            list.add(CharacterShortcut(UUID.randomUUID().toString(), finalLabel, cleanName))
        }
        saveCharacters(list)
        _state.value = current.copy(characterShortcuts = list)
    }

    fun deleteCharacterShortcut(id: String) {
        val current = _state.value
        val nextList = current.characterShortcuts.filterNot { it.id == id }
        saveCharacters(nextList)
        _state.value = current.copy(characterShortcuts = nextList)
    }

    fun addPunctuation(label: String, insertText: String, cursorBack: Int) {
        val cleanInsert = insertText
        if (cleanInsert.isEmpty()) return
        val cleanLabel = label.trim().ifEmpty { cleanInsert }
        val clampedBack = cursorBack.coerceIn(0, cleanInsert.length)
        val current = _state.value
        val nextList = current.quickPunctuations + PunctuationShortcut(
            id = UUID.randomUUID().toString(),
            label = cleanLabel,
            insertText = cleanInsert,
            cursorBack = clampedBack,
        )
        savePunctuations(nextList)
        _state.value = current.copy(quickPunctuations = nextList)
    }

    fun deletePunctuation(id: String) {
        val current = _state.value
        val nextList = current.quickPunctuations.filterNot { it.id == id }
        savePunctuations(nextList)
        _state.value = current.copy(quickPunctuations = nextList)
    }

    fun resetDefaultPunctuations() {
        val defaults = defaultPunctuations()
        savePunctuations(defaults)
        _state.value = _state.value.copy(quickPunctuations = defaults)
    }

    private fun loadState(): NovelWorkspaceState {
        val chapters = loadChapters()
        val savedActive = prefs.getString(KEY_ACTIVE_CHAPTER_ID, null)
        val activeId = chapters.firstOrNull { it.id == savedActive }?.id ?: chapters.first().id
        return NovelWorkspaceState(
            chapters = chapters,
            activeChapterId = activeId,
            characterShortcuts = loadCharacters(),
            quickPunctuations = loadPunctuations(),
        )
    }

    private fun loadChapters(): List<NovelChapter> {
        val raw = prefs.getString(KEY_CHAPTERS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            NovelChapter(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                title = obj.optString("title").ifBlank { "第${i + 1}章" },
                                body = obj.optString("body"),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                            ),
                        )
                    }
                }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        return listOf(
            NovelChapter(
                id = "chapter_1",
                title = "第一章",
                body = "",
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun saveChapters(chapters: List<NovelChapter>, activeId: String) {
        val arr = JSONArray()
        chapters.forEach { ch ->
            arr.put(
                JSONObject()
                    .put("id", ch.id)
                    .put("title", ch.title)
                    .put("body", ch.body)
                    .put("updatedAt", ch.updatedAt),
            )
        }
        prefs.edit()
            .putString(KEY_CHAPTERS, arr.toString())
            .putString(KEY_ACTIVE_CHAPTER_ID, activeId)
            .apply()
    }

    private fun loadCharacters(): List<CharacterShortcut> {
        val raw = prefs.getString(KEY_CHARACTERS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val label = obj.optString("label")
                        if (label.isNotBlank()) {
                            add(
                                CharacterShortcut(
                                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                    label = label,
                                    name = obj.optString("name"),
                                ),
                            )
                        }
                    }
                }
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return listOf(
            CharacterShortcut("char_protag", "主角", ""),
            CharacterShortcut("char_lead2", "女主", ""),
        )
    }

    private fun saveCharacters(list: List<CharacterShortcut>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("label", c.label)
                    .put("name", c.name),
            )
        }
        prefs.edit().putString(KEY_CHARACTERS, arr.toString()).apply()
    }

    private fun loadPunctuations(): List<PunctuationShortcut> {
        val raw = prefs.getString(KEY_PUNCTUATIONS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val insert = obj.optString("insertText")
                        if (insert.isNotEmpty()) {
                            add(
                                PunctuationShortcut(
                                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                    label = obj.optString("label").ifBlank { insert },
                                    insertText = insert,
                                    cursorBack = obj.optInt("cursorBack", 0),
                                ),
                            )
                        }
                    }
                }
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return defaultPunctuations()
    }

    private fun savePunctuations(list: List<PunctuationShortcut>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("insertText", p.insertText)
                    .put("cursorBack", p.cursorBack),
            )
        }
        prefs.edit().putString(KEY_PUNCTUATIONS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_CHAPTERS = "chapters_json"
        private const val KEY_ACTIVE_CHAPTER_ID = "active_chapter_id"
        private const val KEY_CHARACTERS = "character_shortcuts_json"
        private const val KEY_PUNCTUATIONS = "quick_punctuations_json"

        fun defaultPunctuations(): List<PunctuationShortcut> = listOf(
            PunctuationShortcut("p_quote", "“”", "“”", cursorBack = 1),
            PunctuationShortcut("p_comma", "，", "，"),
            PunctuationShortcut("p_period", "。", "。"),
            PunctuationShortcut("p_exclam", "！", "！"),
            PunctuationShortcut("p_quest", "？", "？"),
            PunctuationShortcut("p_ellipsis", "……", "……"),
            PunctuationShortcut("p_dash", "——", "——"),
            PunctuationShortcut("p_semi", "；", "；"),
            PunctuationShortcut("p_colon", "：", "："),
            PunctuationShortcut("p_bracket", "【】", "【】", cursorBack = 1),
            PunctuationShortcut("p_paren", "（）", "（）", cursorBack = 1),
            PunctuationShortcut("p_enum", "、", "、"),
            PunctuationShortcut("p_para", "↵缩进", "\n　　"),
        )
    }
}
