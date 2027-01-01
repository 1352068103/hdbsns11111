package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EmojiItem(
    val glyph: String,
    val groupSlug: String,
    val version: String = "",
    val name: String = "",
)

data class EmojiCategory(
    val slug: String,
    val label: String,
    val items: List<String>,
)

data class KaomojiCategory(
    val slug: String,
    val label: String,
    val items: List<String>,
)

data class EmojiKaomojiMeta(
    val emojiCount: Int = 0,
    val kaomojiCount: Int = 0,
    val emojiVersion: String = "17.0",
    val lastUpdatedAt: Long = 0L,
    val lastMirror: String = "内置离线版",
    val autoUpdateEnabled: Boolean = true,
)

data class EmojiKaomojiSnapshot(
    val emojiCategories: List<EmojiCategory> = emptyList(),
    val kaomojiCategories: List<KaomojiCategory> = emptyList(),
    val recentEmojis: List<String> = emptyList(),
    val recentKaomoji: List<String> = emptyList(),
    val meta: EmojiKaomojiMeta = EmojiKaomojiMeta(),
)

/**
 * Local TSV-backed storage for Unicode Emoji (up to latest Emoji 17.0+) and Kaomoji (颜文字).
 * Loads bundled offline assets immediately on first run, caches auto-updated catalogs on disk,
 * persists recently used items, and stays synchronized live between MainViewModel and the system IME.
 */
class EmojiKaomojiStore(context: Context) {

    private val appContext = context.applicationContext
    private val emojiCacheFile = File(appContext.filesDir, EMOJI_CACHE_FILE)
    private val kaomojiCacheFile = File(appContext.filesDir, KAOMOJI_CACHE_FILE)
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private var loadedRevision = -1L

    private val _snapshot = MutableStateFlow(EmojiKaomojiSnapshot())
    val snapshot: StateFlow<EmojiKaomojiSnapshot> = _snapshot.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_REVISION || key == KEY_AUTO_UPDATE) {
            reloadIfRevisionChanged()
        }
    }

    init {
        reloadFromDisk()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun getSnapshot(): EmojiKaomojiSnapshot = _snapshot.value

    fun reloadFromDisk() {
        synchronized(lock) {
            loadedRevision = prefs.getLong(KEY_REVISION, 0L)
            val (emojiVersion, emojiEntries) = readEmojiSourceLocked()
            val kaomojiEntries = readKaomojiSourceLocked()
            val recentEmojis = readRecentList(KEY_RECENT_EMOJIS)
            val recentKaomoji = readRecentList(KEY_RECENT_KAOMOJI)

            val emojiCategories = buildEmojiCategories(emojiEntries, recentEmojis)
            val kaomojiCategories = buildKaomojiCategories(kaomojiEntries, recentKaomoji)

            val meta = EmojiKaomojiMeta(
                emojiCount = emojiEntries.size,
                kaomojiCount = kaomojiEntries.size,
                emojiVersion = prefs.getString(KEY_EMOJI_VERSION, null)?.ifBlank { null } ?: emojiVersion,
                lastUpdatedAt = prefs.getLong(KEY_LAST_UPDATED_AT, 0L),
                lastMirror = prefs.getString(KEY_LAST_MIRROR, "内置离线版").orEmpty().ifBlank { "内置离线版" },
                autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true),
            )
            _snapshot.value = EmojiKaomojiSnapshot(
                emojiCategories = emojiCategories,
                kaomojiCategories = kaomojiCategories,
                recentEmojis = recentEmojis,
                recentKaomoji = recentKaomoji,
                meta = meta,
            )
        }
    }

    fun reloadIfRevisionChanged() {
        synchronized(lock) {
            val rev = prefs.getLong(KEY_REVISION, 0L)
            if (rev != loadedRevision) {
                reloadFromDisk()
            } else {
                val autoEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true)
                val cur = _snapshot.value
                if (cur.meta.autoUpdateEnabled != autoEnabled) {
                    _snapshot.value = cur.copy(meta = cur.meta.copy(autoUpdateEnabled = autoEnabled))
                }
            }
        }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        synchronized(lock) {
            val nextRev = prefs.getLong(KEY_REVISION, 0L) + 1L
            loadedRevision = nextRev
            prefs.edit()
                .putBoolean(KEY_AUTO_UPDATE, enabled)
                .putLong(KEY_REVISION, nextRev)
                .apply()
            val cur = _snapshot.value
            _snapshot.value = cur.copy(meta = cur.meta.copy(autoUpdateEnabled = enabled))
        }
    }

    fun shouldAutoUpdateNow(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!prefs.getBoolean(KEY_AUTO_UPDATE, true)) return false
        val lastAt = prefs.getLong(KEY_LAST_UPDATED_AT, 0L)
        if (lastAt <= 0L) return true
        return (nowMillis - lastAt) >= AUTO_UPDATE_INTERVAL_MS
    }

    fun recordEmojiUsed(glyph: String) {
        if (glyph.isBlank()) return
        synchronized(lock) {
            val next = (listOf(glyph) + readRecentList(KEY_RECENT_EMOJIS).filterNot { it == glyph })
                .take(MAX_RECENT_ITEMS)
            writeRecentListAndBump(KEY_RECENT_EMOJIS, next)
            val cur = _snapshot.value
            val updatedCats = cur.emojiCategories.map { cat ->
                if (cat.slug == RECENT_SLUG) cat.copy(items = next) else cat
            }
            _snapshot.value = cur.copy(
                recentEmojis = next,
                emojiCategories = if (updatedCats.any { it.slug == RECENT_SLUG }) {
                    updatedCats
                } else {
                    listOf(EmojiCategory(RECENT_SLUG, "常用", next)) + updatedCats
                },
            )
        }
    }

    fun recordKaomojiUsed(text: String) {
        if (text.isBlank()) return
        synchronized(lock) {
            val next = (listOf(text) + readRecentList(KEY_RECENT_KAOMOJI).filterNot { it == text })
                .take(MAX_RECENT_ITEMS)
            writeRecentListAndBump(KEY_RECENT_KAOMOJI, next)
            val cur = _snapshot.value
            val updatedCats = cur.kaomojiCategories.map { cat ->
                if (cat.slug == RECENT_SLUG) cat.copy(items = next) else cat
            }
            _snapshot.value = cur.copy(
                recentKaomoji = next,
                kaomojiCategories = if (updatedCats.any { it.slug == RECENT_SLUG }) {
                    updatedCats
                } else {
                    listOf(KaomojiCategory(RECENT_SLUG, "常用", next)) + updatedCats
                },
            )
        }
    }

    fun applyRemoteUpdate(
        emojis: List<EmojiItem>,
        emojiVersion: String,
        kaomoji: List<Pair<String, String>>,
        mirrorName: String,
        updatedAtMillis: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            if (emojis.isNotEmpty()) {
                writeEmojiCacheLocked(emojis, emojiVersion)
            }
            if (kaomoji.isNotEmpty()) {
                writeKaomojiCacheLocked(kaomoji)
            }
            val nextRev = prefs.getLong(KEY_REVISION, 0L) + 1L
            loadedRevision = nextRev
            val editor = prefs.edit()
                .putLong(KEY_REVISION, nextRev)
                .putLong(KEY_LAST_UPDATED_AT, updatedAtMillis)
                .putString(KEY_LAST_MIRROR, mirrorName)
            if (emojiVersion.isNotBlank() && emojis.isNotEmpty()) {
                editor.putString(KEY_EMOJI_VERSION, emojiVersion)
            }
            editor.apply()
            reloadFromDisk()
        }
    }

    private fun readRecentList(key: String): List<String> {
        val raw = prefs.getString(key, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(RECENT_SEP).filter { it.isNotEmpty() }
    }

    private fun writeRecentListAndBump(key: String, list: List<String>) {
        val nextRev = prefs.getLong(KEY_REVISION, 0L) + 1L
        loadedRevision = nextRev
        prefs.edit()
            .putString(key, list.joinToString(RECENT_SEP))
            .putLong(KEY_REVISION, nextRev)
            .apply()
    }

    private fun readEmojiSourceLocked(): Pair<String, List<EmojiItem>> {
        if (emojiCacheFile.exists()) {
            try {
                emojiCacheFile.bufferedReader(Charsets.UTF_8).use { reader ->
                    val parsed = parseEmojiTsv(reader)
                    if (parsed.second.isNotEmpty()) return parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed reading cached emoji TSV", e)
            }
        }
        return try {
            appContext.assets.open(EMOJI_ASSET).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 16 * 1024).use { reader ->
                    val parsed = parseEmojiTsv(reader)
                    if (parsed.second.isNotEmpty()) parsed else "17.0" to FALLBACK_EMOJIS
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading bundled emoji asset", e)
            "17.0" to FALLBACK_EMOJIS
        }
    }

    private fun readKaomojiSourceLocked(): List<Pair<String, String>> {
        if (kaomojiCacheFile.exists()) {
            try {
                kaomojiCacheFile.bufferedReader(Charsets.UTF_8).use { reader ->
                    val parsed = parseKaomojiTsv(reader)
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed reading cached kaomoji TSV", e)
            }
        }
        return try {
            appContext.assets.open(KAOMOJI_ASSET).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 16 * 1024).use { reader ->
                    val parsed = parseKaomojiTsv(reader)
                    parsed.ifEmpty { FALLBACK_KAOMOJI }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading bundled kaomoji asset", e)
            FALLBACK_KAOMOJI
        }
    }

    private fun writeEmojiCacheLocked(items: List<EmojiItem>, version: String) {
        val tmp = File(emojiCacheFile.parentFile, "$EMOJI_CACHE_FILE.tmp")
        BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8), 16 * 1024).use { w ->
            w.write("#emoji_version=$version\n")
            for (e in items) {
                val safeName = e.name.replace("\t", " ").replace("\n", " ")
                w.write(e.groupSlug)
                w.write("\t")
                w.write(e.glyph)
                w.write("\t")
                w.write(e.version)
                w.write("\t")
                w.write(safeName)
                w.write("\n")
            }
        }
        if (emojiCacheFile.exists()) emojiCacheFile.delete()
        if (!tmp.renameTo(emojiCacheFile)) {
            tmp.copyTo(emojiCacheFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun writeKaomojiCacheLocked(items: List<Pair<String, String>>) {
        val tmp = File(kaomojiCacheFile.parentFile, "$KAOMOJI_CACHE_FILE.tmp")
        BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8), 16 * 1024).use { w ->
            w.write("#source=kaomojikan\n")
            for ((cat, text) in items) {
                val clean = text.replace("\t", " ").replace("\n", " ").trim()
                if (clean.isEmpty()) continue
                w.write(cat)
                w.write("\t")
                w.write(clean)
                w.write("\n")
            }
        }
        if (kaomojiCacheFile.exists()) kaomojiCacheFile.delete()
        if (!tmp.renameTo(kaomojiCacheFile)) {
            tmp.copyTo(kaomojiCacheFile, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        private const val TAG = "EmojiKaomojiStore"
        private const val EMOJI_ASSET = "bundled_emoji.tsv"
        private const val KAOMOJI_ASSET = "bundled_kaomoji.tsv"
        private const val EMOJI_CACHE_FILE = "zhijian_emoji_cache.tsv"
        private const val KAOMOJI_CACHE_FILE = "zhijian_kaomoji_cache.tsv"
        private const val PREFS_NAME = "zhijian_emoji_kaomoji_meta"
        private const val KEY_REVISION = "rev"
        private const val KEY_EMOJI_VERSION = "emoji_version"
        private const val KEY_LAST_UPDATED_AT = "last_updated_at"
        private const val KEY_LAST_MIRROR = "last_mirror"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val KEY_RECENT_KAOMOJI = "recent_kaomoji"
        private const val RECENT_SEP = "\u001F"
        private const val MAX_RECENT_ITEMS = 32
        const val RECENT_SLUG = "recent"
        const val AUTO_UPDATE_INTERVAL_MS: Long = 7L * 24L * 60L * 60L * 1000L

        private val EMOJI_GROUP_LABELS: List<Pair<String, String>> = listOf(
            "smileys_emotion" to "表情",
            "people_body" to "手势",
            "animals_nature" to "动物",
            "food_drink" to "美食",
            "travel_places" to "旅行",
            "activities" to "活动",
            "objects" to "物品",
            "symbols" to "符号",
            "flags" to "旗帜",
        )

        private val KAOMOJI_GROUP_ORDER: List<Pair<String, String>> = listOf(
            "cute" to "可爱",
            "ureshii" to "开心",
            "egao" to "笑脸",
            "suki" to "喜欢",
            "tereru" to "害羞",
            "kirakira" to "闪亮",
            "cry" to "哭哭",
            "okoru" to "生气",
            "bikkuri" to "惊讶",
            "nemui" to "困困",
            "animal" to "动物",
            "nadenade" to "贴贴",
            "chira" to "偷看",
            "tehepero" to "吐舌",
            "ouen" to "应援",
            "mogumogu" to "干饭",
            "nageru" to "丢出",
            "taoreru" to "躺平",
        )

        internal fun parseEmojiTsv(reader: BufferedReader): Pair<String, List<EmojiItem>> {
            var version = "17.0"
            val out = ArrayList<EmojiItem>(2000)
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) continue
                if (line.startsWith("#emoji_version=")) {
                    version = line.removePrefix("#emoji_version=").trim().ifBlank { "17.0" }
                    continue
                }
                if (line.startsWith("#")) continue
                val cols = line.split('\t')
                if (cols.size >= 2 && cols[0].isNotEmpty() && cols[1].isNotEmpty()) {
                    out.add(
                        EmojiItem(
                            groupSlug = cols[0],
                            glyph = cols[1],
                            version = cols.getOrElse(2) { "" },
                            name = cols.getOrElse(3) { "" },
                        ),
                    )
                }
            }
            return version to out
        }

        internal fun parseKaomojiTsv(reader: BufferedReader): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>(1800)
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank() || line.startsWith("#")) continue
                val idx = line.indexOf('\t')
                if (idx <= 0 || idx >= line.lastIndex) continue
                val cat = line.substring(0, idx).trim()
                val text = line.substring(idx + 1).trim()
                if (cat.isNotEmpty() && text.isNotEmpty()) {
                    out.add(cat to text)
                }
            }
            return out
        }

        private fun buildEmojiCategories(
            entries: List<EmojiItem>,
            recents: List<String>,
        ): List<EmojiCategory> {
            val grouped = LinkedHashMap<String, MutableList<String>>()
            for (item in entries) {
                grouped.getOrPut(item.groupSlug) { mutableListOf() }.add(item.glyph)
            }
            val result = ArrayList<EmojiCategory>(EMOJI_GROUP_LABELS.size + 1)
            val recentList = recents.ifEmpty {
                listOf("😀", "😂", "🤣", "😊", "🥰", "😍", "😘", "🤔", "😭", "🥹", "👍", "🙏", "❤️", "🔥", "✨", "🎉")
            }
            result.add(EmojiCategory(RECENT_SLUG, "常用", recentList))
            for ((slug, label) in EMOJI_GROUP_LABELS) {
                val items = grouped.remove(slug)
                if (!items.isNullOrEmpty()) {
                    result.add(EmojiCategory(slug, label, items))
                }
            }
            for ((slug, items) in grouped) {
                if (items.isNotEmpty()) {
                    result.add(EmojiCategory(slug, "更多", items))
                }
            }
            return result
        }

        private fun buildKaomojiCategories(
            entries: List<Pair<String, String>>,
            recents: List<String>,
        ): List<KaomojiCategory> {
            val grouped = LinkedHashMap<String, MutableList<String>>()
            val more = mutableListOf<String>()
            val knownSlugs = KAOMOJI_GROUP_ORDER.mapTo(HashSet()) { it.first }
            for ((cat, text) in entries) {
                val mappedCat = when (cat) {
                    in knownSlugs -> cat
                    "ryosangata", "emoji", "copype", "otaku", "aa" -> "more"
                    else -> "more"
                }
                if (mappedCat == "more") {
                    if (more.size < 220) more.add(text)
                } else {
                    grouped.getOrPut(mappedCat) { mutableListOf() }.add(text)
                }
            }
            val result = ArrayList<KaomojiCategory>(KAOMOJI_GROUP_ORDER.size + 2)
            val recentList = recents.ifEmpty {
                listOf(
                    "(´▽｀)", "(≧▽≦)", "(｡•ㅅ•｡)", "(๑•̀ㅂ•́)و✧",
                    "(つ≧▽≦)つ", "( ´•̥̥̥ω•̥̥̥` )", "(￣▽￣)／", "(¬_¬)",
                    "(╯°□°）╯︵ ┻━┻", "(=•ω•=)", "(｡•́︿•̀｡)", "(*/ω＼*)",
                    "ヾ(≧▽≦*)o", "(oﾟvﾟ)ノ", "(￣～￣)", "ಥ_ಥ",
                )
            }
            result.add(KaomojiCategory(RECENT_SLUG, "常用", recentList))
            for ((slug, label) in KAOMOJI_GROUP_ORDER) {
                val items = grouped[slug]
                if (!items.isNullOrEmpty()) {
                    result.add(KaomojiCategory(slug, label, items))
                }
            }
            if (more.isNotEmpty()) {
                result.add(KaomojiCategory("more", "更多", more))
            }
            return result
        }

        private val FALLBACK_EMOJIS: List<EmojiItem> = listOf(
            "😀", "😃", "😄", "😁", "😂", "🤣", "😊", "🥰", "😍", "😘", "😭", "🥹",
            "🤔", "😎", "🥺", "🙏", "👍", "👎", "👏", "❤️", "🔥", "✨", "🎉", "💯",
        ).map { EmojiItem(it, "smileys_emotion", "17.0") }

        private val FALLBACK_KAOMOJI: List<Pair<String, String>> = listOf(
            "cute" to "(｡•ㅅ•｡)",
            "cute" to "(*/ω＼*)",
            "ureshii" to "(≧▽≦)",
            "ureshii" to "ヾ(≧▽≦*)o",
            "egao" to "(´▽｀)",
            "suki" to "(つ≧▽≦)つ",
            "cry" to "( ´•̥̥̥ω•̥̥̥` )",
            "okoru" to "(╯°□°）╯︵ ┻━┻",
            "ouen" to "(๑•̀ㅂ•́)و✧",
            "animal" to "(=•ω•=)",
        )
    }
}
