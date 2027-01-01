package com.example.data

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class EmojiKaomojiSyncResult(
    val emojiCount: Int,
    val emojiVersion: String,
    val kaomojiCount: Int,
    val usedMirror: String,
    val updatedAtMillis: Long,
    val emojis: List<EmojiItem>,
    val kaomoji: List<Pair<String, String>>,
)

/**
 * Fetches the latest Unicode Emoji (`muan/unicode-emoji-json`) and Kaomoji (`kaomojikan/kaomoji-data`)
 * via jsDelivr CDN, GitHub Raw, and GH Proxy mirrors (with zero API keys required).
 */
object EmojiKaomojiSyncRepository {

    val emojiMirrorUrls: List<Pair<String, String>> = listOf(
        "jsDelivr CDN" to "https://cdn.jsdelivr.net/gh/muan/unicode-emoji-json@main/data-by-group.json",
        "GitHub Raw" to "https://raw.githubusercontent.com/muan/unicode-emoji-json/main/data-by-group.json",
        "GitHub Proxy" to "https://gh-proxy.com/https://raw.githubusercontent.com/muan/unicode-emoji-json/main/data-by-group.json",
    )

    val kaomojiMirrorUrls: List<Pair<String, String>> = listOf(
        "jsDelivr CDN" to "https://cdn.jsdelivr.net/gh/kaomojikan/kaomoji-data@main/kaomoji.json",
        "GitHub Raw" to "https://raw.githubusercontent.com/kaomojikan/kaomoji-data/main/kaomoji.json",
        "GitHub Proxy" to "https://gh-proxy.com/https://raw.githubusercontent.com/kaomojikan/kaomoji-data/main/kaomoji.json",
    )

    suspend fun fetchLatest(
        onProgress: (String) -> Unit = {},
    ): EmojiKaomojiSyncResult = withContext(Dispatchers.IO) {
        onProgress("正在检查最新 Unicode Emoji...")
        val (emojiRes, emojiMirror) = fetchWithMirrors(emojiMirrorUrls) { json ->
            parseEmojiGroupJson(json)
        }
        val (emojiVersion, emojis) = emojiRes

        onProgress("正在检查最新颜文字库...")
        val (kaomoji, kaoMirror) = fetchWithMirrors(kaomojiMirrorUrls) { json ->
            parseKaomojiJson(json)
        }

        if (emojis.isEmpty() && kaomoji.isEmpty()) {
            throw IOException("未能解析到有效的 Emoji 或颜文字数据")
        }

        EmojiKaomojiSyncResult(
            emojiCount = emojis.size,
            emojiVersion = emojiVersion,
            kaomojiCount = kaomoji.size,
            usedMirror = if (emojiMirror == kaoMirror) emojiMirror else "$emojiMirror / $kaoMirror",
            updatedAtMillis = System.currentTimeMillis(),
            emojis = emojis,
            kaomoji = kaomoji,
        )
    }

    internal fun parseEmojiGroupJson(rawJson: String): Pair<String, List<EmojiItem>> {
        val groups = JSONArray(rawJson)
        val out = ArrayList<EmojiItem>(2000)
        var maxVersionNum = 0f
        var maxVersionStr = "17.0"
        for (i in 0 until groups.length()) {
            val grp = groups.optJSONObject(i) ?: continue
            val slug = grp.optString("slug").trim()
            if (slug.isEmpty()) continue
            val arr = grp.optJSONArray("emojis") ?: continue
            for (j in 0 until arr.length()) {
                val obj = arr.optJSONObject(j) ?: continue
                val glyph = obj.optString("emoji").trim()
                if (glyph.isEmpty()) continue
                val ver = obj.optString("emoji_version").trim()
                val name = obj.optString("name").replace("\t", " ").replace("\n", " ").trim()
                val parsedVer = ver.toFloatOrNull()
                if (parsedVer != null && parsedVer > maxVersionNum) {
                    maxVersionNum = parsedVer
                    maxVersionStr = ver
                }
                out.add(EmojiItem(glyph = glyph, groupSlug = slug, version = ver, name = name))
            }
        }
        return maxVersionStr to out
    }

    internal fun parseKaomojiJson(rawJson: String): List<Pair<String, String>> {
        val arr = JSONArray(rawJson)
        val seen = HashSet<String>(arr.length())
        val out = ArrayList<Pair<String, String>>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val text = obj.optString("text").trim()
            if (text.isEmpty() || text.contains('\n') || text.contains('\r') || text.length > 28) continue
            if (text.contains("名前")) continue
            val cats = obj.optJSONArray("categories")
            val cat = if (cats != null && cats.length() > 0) {
                cats.optString(0).trim().ifEmpty { "cute" }
            } else {
                "cute"
            }
            if (cat == "aa" && text.length > 16) continue
            val clean = text.replace("\t", " ")
            val key = "$cat\u0000$clean"
            if (seen.add(key)) {
                out.add(cat to clean)
            }
        }
        return out
    }

    private fun <T> fetchWithMirrors(
        mirrors: List<Pair<String, String>>,
        parser: (String) -> T,
    ): Pair<T, String> {
        var lastError: Throwable? = null
        for ((name, url) in mirrors) {
            try {
                val body = httpGet(url)
                if (body.isNotBlank()) {
                    return parser(body) to name
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException(
            "更新失败：${lastError?.localizedMessage ?: "网络不可达"}，请稍后重试。",
            lastError,
        )
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "ZhiJianIME/1.0 (Android)")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            val rawStream = conn.inputStream
            val stream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                GZIPInputStream(rawStream)
            } else {
                rawStream
            }
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32 * 1024).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
