package com.example.data

import com.example.engine.ImportedLexEntry
import com.example.engine.RimeDictParser
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Official `iDvel/rime-ice` (雾凇拼音) upstream dictionary tables under `cn_dicts/`.
 */
enum class RimeIceTable(
    val id: String,
    val title: String,
    val subtitle: String,
    val repoPath: String,
    val sourceTag: String,
    val maxKeepEntries: Int,
    val defaultSelected: Boolean,
) {
    HANZI_8105(
        id = "8105",
        title = "8105 常用单字表",
        subtitle = "《通用规范汉字表》一二级 8105 字与精准字频",
        repoPath = "cn_dicts/8105.dict.yaml",
        sourceTag = "雾凇8105",
        maxKeepEntries = 10_000,
        defaultSelected = true,
    ),
    BASE(
        id = "base",
        title = "base 核心词库",
        subtitle = "雾凇日常高频词组与成语（保留高权重前 60,000 词）",
        repoPath = "cn_dicts/base.dict.yaml",
        sourceTag = "雾凇基础",
        maxKeepEntries = 60_000,
        defaultSelected = true,
    ),
    OTHERS(
        id = "others",
        title = "others 补充词库",
        subtitle = "常见口语、特殊词组与实用补充词",
        repoPath = "cn_dicts/others.dict.yaml",
        sourceTag = "雾凇补充",
        maxKeepEntries = 10_000,
        defaultSelected = true,
    ),
    EXT(
        id = "ext",
        title = "ext 扩展词库",
        subtitle = "更丰富的领域与长词覆盖（保留前 20,000 词）",
        repoPath = "cn_dicts/ext.dict.yaml",
        sourceTag = "雾凇扩展",
        maxKeepEntries = 20_000,
        defaultSelected = false,
    ),
}

data class RimeIceSyncSummary(
    val totalImportedEntries: Int,
    val syncedTables: List<RimeIceTable>,
    val usedMirror: String,
    val syncedAtMillis: Long,
)

/**
 * Downloads and streams authentic `.dict.yaml` lexicons directly from the official
 * `iDvel/rime-ice` (雾凇拼音) GitHub repository via CDN / GitHub raw mirrors.
 */
object RimeIceSyncRepository {

    fun mirrorUrlsFor(repoPath: String): List<Pair<String, String>> = listOf(
        "jsDelivr CDN" to "https://cdn.jsdelivr.net/gh/iDvel/rime-ice@main/$repoPath",
        "GitHub Raw" to "https://raw.githubusercontent.com/iDvel/rime-ice/main/$repoPath",
        "GitHub Proxy" to "https://gh-proxy.com/https://raw.githubusercontent.com/iDvel/rime-ice/main/$repoPath",
    )

    suspend fun syncTables(
        tables: List<RimeIceTable>,
        onProgress: (table: RimeIceTable, index: Int, total: Int, mirrorName: String) -> Unit = { _, _, _, _ -> },
    ): Pair<List<ImportedLexEntry>, RimeIceSyncSummary> = withContext(Dispatchers.IO) {
        val targetTables = tables.ifEmpty { RimeIceTable.entries.filter { it.defaultSelected } }
        val allParsed = ArrayList<ImportedLexEntry>(24_000)
        var lastMirrorUsed = "jsDelivr CDN"

        targetTables.forEachIndexed { idx, table ->
            onProgress(table, idx + 1, targetTables.size, lastMirrorUsed)
            val (entries, mirror) = fetchAndParseTable(table)
            lastMirrorUsed = mirror
            allParsed.addAll(entries)
        }

        val summary = RimeIceSyncSummary(
            totalImportedEntries = allParsed.size,
            syncedTables = targetTables,
            usedMirror = lastMirrorUsed,
            syncedAtMillis = System.currentTimeMillis(),
        )
        allParsed to summary
    }

    private fun fetchAndParseTable(table: RimeIceTable): Pair<List<ImportedLexEntry>, String> {
        val mirrors = mirrorUrlsFor(table.repoPath)
        var lastError: Throwable? = null

        for ((mirrorName, urlString) in mirrors) {
            try {
                val parsed = openReaderAndParse(urlString, table)
                if (parsed.isNotEmpty()) {
                    return parsed to mirrorName
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException(
            "拉取雾凇「${table.title}」失败：${lastError?.localizedMessage ?: "网络不可达"}。请检查网络连接或改用本地 .dict.yaml 文件导入。",
            lastError,
        )
    }

    private fun openReaderAndParse(urlString: String, table: RimeIceTable): List<ImportedLexEntry> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 30_000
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
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32 * 1024).use { reader ->
                RimeDictParser.parseReader(
                    reader = reader,
                    sourceTag = table.sourceTag,
                    maxEntries = table.maxKeepEntries,
                )
            }
        } finally {
            conn.disconnect()
        }
    }
}
