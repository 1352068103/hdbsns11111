package com.example.engine

import java.io.BufferedReader
import java.util.PriorityQueue

/**
 * Single entry parsed from an external Rime `.dict.yaml` or custom `.txt` phrase dictionary.
 */
data class ImportedLexEntry(
    val word: String,
    val pinyin: String,    // compact lowercase, e.g. "nihaoshijie"
    val initials: String,  // shorthand initials, e.g. "nhsj"
    val t9: String,        // 9-key digits, e.g. "64426744543"
    val weight: Int = 100,
    val sourceTag: String = "导入词库",
)

/**
 * Fast O(1) indexed view of all imported external / personal dictionaries.
 */
data class ImportedLexiconIndex(
    val entries: List<ImportedLexEntry> = emptyList(),
    val byPinyin: Map<String, List<ImportedLexEntry>> = emptyMap(),
    val byInitials: Map<String, List<ImportedLexEntry>> = emptyMap(),
    val byT9: Map<String, List<ImportedLexEntry>> = emptyMap(),
) {
    val size: Int get() = entries.size

    /**
     * Resolve incomplete Pinyin through the existing exact index. This scans distinct
     * Pinyin keys, not all dictionary entries, and avoids duplicating every entry into
     * up to eleven additional prefix buckets (which can exhaust memory on large packs).
     */
    fun findPinyinPrefix(prefix: String, limit: Int = 8): List<ImportedLexEntry> {
        if (prefix.length < 2 || limit <= 0) return emptyList()
        return byPinyin.asSequence()
            .filter { (pinyin, _) -> pinyin.startsWith(prefix) && pinyin.length > prefix.length }
            .flatMap { it.value.asSequence() }
            .sortedWith(
                compareByDescending<ImportedLexEntry> { it.weight }
                    .thenBy { it.pinyin }
                    .thenBy { it.word },
            )
            .take(limit)
            .toList()
    }

    companion object {
        val EMPTY = ImportedLexiconIndex()

        fun fromEntries(entries: List<ImportedLexEntry>): ImportedLexiconIndex {
            if (entries.isEmpty()) return EMPTY
            val sorted = entries
                .distinctBy { "${it.pinyin}\u0000${it.word}" }
                .sortedWith(
                    compareBy<ImportedLexEntry> { it.sourceTag.startsWith("内置") }
                        .thenByDescending { it.weight },
                )
            val byPinyin = HashMap<String, MutableList<ImportedLexEntry>>()
            val byInitials = HashMap<String, MutableList<ImportedLexEntry>>()
            val byT9 = HashMap<String, MutableList<ImportedLexEntry>>()
            for (e in sorted) {
                if (e.pinyin.isNotEmpty()) {
                    byPinyin.getOrPut(e.pinyin) { mutableListOf() }.add(e)
                }
                if (e.initials.length >= 2) {
                    byInitials.getOrPut(e.initials) { mutableListOf() }.add(e)
                }
                if (e.t9.isNotEmpty()) {
                    byT9.getOrPut(e.t9) { mutableListOf() }.add(e)
                }
            }
            return ImportedLexiconIndex(
                entries = sorted,
                byPinyin = byPinyin,
                byInitials = byInitials,
                byT9 = byT9,
            )
        }
    }
}

/**
 * Parses Rime `.dict.yaml` (雾凇拼音 / 白霜词库格式) and simple `.txt` custom dictionaries
 * (`词\t拼音\t权重`, `缩写\t词条`, `缩写=词条`, or plain Chinese word lists).
 */
object RimeDictParser {

    // Keep every observed pronunciation. Picking the first syllable silently creates
    // wrong dictionary entries for polyphonic characters (重、行、长、乐、转...).
    private val charToPinyinCandidates: Map<Char, Set<String>> by lazy {
        val map = HashMap<Char, MutableSet<String>>(4096)
        for ((syllable, chars) in FullPinyinSyllables.map) {
            for (word in chars) {
                val ch = word.firstOrNull() ?: continue
                map.getOrPut(ch) { linkedSetOf() }.add(syllable)
            }
        }
        map.mapValues { (_, values) -> values.toSet() }
    }

    // Phrase-level readings override character ambiguity. Unknown polyphonic phrases
    // are not guessed during plain word-list import.
    private val knownPhrasePinyin = mapOf(
        "重庆" to "chongqing",
        "银行" to "yinhang",
        "行为" to "xingwei",
        "音乐" to "yinyue",
        "长大" to "zhangda",
        "长度" to "changdu",
        "重复" to "chongfu",
        "重要" to "zhongyao",
        "重新" to "chongxin",
        "角色" to "juese",
        "转身离开" to "zhuanshenlikai",
        "重庆市" to "chongqingshi",
        "重新开始" to "chongxinkaishi",
        "重量" to "zhongliang",
        "重心" to "zhongxin",
        "重点" to "zhongdian",
        "重视" to "zhongshi",
        "重力" to "zhongli",
        "重伤" to "zhongshang",
        "重生" to "chongsheng",
        "重复使用" to "chongfushiyong",
        "重播" to "chongbo",
        "重装" to "chongzhuang",
        "银行家" to "yinhangjia",
        "行业" to "hangye",
        "行走" to "xingzou",
        "行动" to "xingdong",
        "行人" to "xingren",
        "行李" to "xingli",
        "旅行" to "lvxing",
        "举行" to "juxing",
        "行为艺术" to "xingweiyishu",
        "长短" to "changduan",
        "长处" to "changchu",
        "长远" to "changyuan",
        "长江" to "changjiang",
        "长度单位" to "changdudanwei",
        "长袖" to "changxiu",
        "长发" to "changfa",
        "长相" to "zhangxiang",
        "长辈" to "zhangbei",
        "成长" to "chengzhang",
        "校长" to "xiaozhang",
        "队长" to "duizhang",
        "家长" to "jiazhang",
        "长官" to "zhangguan",
        "快乐" to "kuaile",
        "乐趣" to "lequ",
        "乐观" to "leguan",
        "乐意" to "leyi",
        "音乐会" to "yinyuehui",
        "乐器" to "yueqi",
        "乐队" to "yuedui",
        "乐曲" to "yuequ",
        "乐章" to "yuezhang",
        "好学" to "haoxue",
        "学习" to "xuexi",
        "好好学习" to "haohaoxuexi",
        "爱好" to "aihao",
        "好奇" to "haoqi",
        "好客" to "haoke",
        "好吃" to "haochi",
        "好看" to "haokan",
        "好人" to "haoren",
        "好坏" to "haohuai",
        "好处" to "haochu",
        "好事" to "haoshi",
        "好胜" to "haosheng",
        "好强" to "haoqiang",
        "薄荷" to "bohe",
        "薄弱" to "boruo",
        "单薄" to "danbo",
        "薄饼" to "baobing",
        "处理" to "chuli",
        "处于" to "chuyu",
        "到处" to "daochu",
        "处长" to "chuzhang",
        "处分" to "chufen",
        "处罚" to "chufa",
        "处方" to "chufang",
        "给予" to "jiyu",
        "给力" to "geili",
        "送给" to "songgei",
        "还钱" to "huanqian",
        "还是" to "haishi",
        "还好" to "haihao",
        "还给" to "huangei",
        "还书" to "huanshu",
        "还原" to "huanyuan",
        "参加" to "canjia",
        "参差" to "cenci",
        "人参" to "renshen",
        "参谋" to "canmou",
        "参照" to "canzhao",
        "参观" to "canguan",
        "参赛" to "cansai",
        "参选" to "canxuan",
        "便宜" to "pianyi",
        "方便" to "fangbian",
        "便捷" to "bianjie",
        "便利" to "bianli",
        "便当" to "biandang",
        "大夫" to "daifu",
        "丈夫" to "zhangfu",
        "夫人" to "furen",
        "数学" to "shuxue",
        "数数" to "shushu",
        "数量" to "shuliang",
        "数目" to "shumu",
        "数码" to "shuma",
        "数字" to "shuzi",
        "数一数二" to "shuyishuer",
        "看着" to "kanzhe",
        "着急" to "zhaoji",
        "着火" to "zhaohuo",
        "着凉" to "zhaoliang",
        "着重" to "zhuozhong",
        "着手" to "zhuoshou",
        "着陆" to "zhuolu",
        "着迷" to "zhaomi",
        "着装" to "zhuozhuang",
        "朝阳" to "chaoyang",
        "朝向" to "chaoxiang",
        "朝代" to "chaodai",
        "朝气" to "zhaoqi",
        "朝鲜" to "chaoxian",
        "朝霞" to "zhaoxia",
        "厦门" to "xiamen",
        "秘鲁" to "milu",
        "秘密" to "mimi",
        "秘密文件" to "mimiwenjian",
        "强迫" to "qiangpo",
        "勉强" to "mianqiang",
        "强大" to "qiangda",
        "倔强" to "juejiang",
        "强词夺理" to "qiangciduoli",
        "差别" to "chabie",
        "差不多" to "chabuduo",
        "差错" to "chacuo",
        "出差" to "chuchai",
        "差使" to "chaishi",
        "差劲" to "chajin",
        "差点" to "chadian",
        "差异" to "chayi",
        "差距" to "chaju",
        "差额" to "chae",
        "落下" to "luoxia",
        "落后" to "luohou",
        "落叶" to "luoye",
        "落枕" to "laozhen",
        "落下帷幕" to "luoxiaweimu",
        "落款" to "luokuan",
        "落水" to "luoshui",
        "落成" to "luocheng",
        "空闲" to "kongxian",
        "空白" to "kongbai",
        "天空" to "tiankong",
        "空地" to "kongdi",
        "空隙" to "kongxi",
        "空间" to "kongjian",
        "空缺" to "kongque",
        "空闲时间" to "kongxianshijian",
        "藏族" to "zangzu",
        "收藏" to "shoucang",
        "宝藏" to "baozang",
        "隐藏" to "yincang",
        "藏起来" to "cangqilai",
        "躲藏" to "duocang",
        "西藏" to "xicang",
        "藏书" to "cangshu",
        "还行" to "haixing",
        "进行" to "jinxing",
        "行不行" to "xingbuxing",
        "银行账户" to "yinhangzhanghu",
        "音乐作品" to "yinyuezuopin",
    )

    fun parse(rawContent: String, sourceTag: String = "导入词库", maxEntries: Int = 60_000): List<ImportedLexEntry> {
        if (rawContent.isBlank()) return emptyList()
        return rawContent.reader().buffered().use { reader ->
            parseReader(reader, sourceTag = sourceTag, maxEntries = maxEntries)
        }
    }

    /**
     * Streams a Rime `.dict.yaml` or `.txt` from a [BufferedReader] and retains the top [maxEntries]
     * entries ranked by weight across the entire A-Z dictionary without buffering the full file in RAM.
     */
    fun parseReader(
        reader: BufferedReader,
        sourceTag: String = "导入词库",
        maxEntries: Int = 60_000,
    ): List<ImportedLexEntry> {
        if (maxEntries <= 0) return emptyList()

        val heap = PriorityQueue<ImportedLexEntry>(minOf(maxEntries + 1, 1024)) { a, b ->
            a.weight.compareTo(b.weight)
        }

        val preHeaderBuffer = ArrayList<String>(64)
        var sawYamlMeta = false
        var passedHeaderEnd = false
        var lineCount = 0

        fun acceptLine(rawLine: String) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return
            val entry = parseSingleLine(line, sourceTag) ?: return
            if (heap.size < maxEntries) {
                heap.add(entry)
            } else {
                val lowest = heap.peek()
                if (lowest != null && entry.weight > lowest.weight) {
                    heap.poll()
                    heap.add(entry)
                }
            }
        }

        while (true) {
            val line = reader.readLine() ?: break
            lineCount++
            if (!passedHeaderEnd && lineCount <= 120) {
                val trimmed = line.trim()
                if (trimmed == "...") {
                    passedHeaderEnd = true
                    preHeaderBuffer.clear()
                    continue
                }
                if (trimmed == "---" ||
                    trimmed.startsWith("name:") ||
                    trimmed.startsWith("version:") ||
                    trimmed.startsWith("sort:") ||
                    trimmed.startsWith("columns:") ||
                    trimmed.startsWith("import_tables:") ||
                    trimmed.startsWith("use_preset_vocabulary:")
                ) {
                    sawYamlMeta = true
                }
                preHeaderBuffer.add(line)
                if (lineCount == 120) {
                    // Flush lines past 120 if there was no `...` marker
                    for (buffered in preHeaderBuffer) {
                        val t = buffered.trim()
                        if (sawYamlMeta && (t == "---" || t.matches(Regex("^[a-zA-Z_]+\\s*:.*")) || t.startsWith("- "))) {
                            continue
                        }
                        acceptLine(buffered)
                    }
                    preHeaderBuffer.clear()
                }
                continue
            }
            acceptLine(line)
        }

        if (preHeaderBuffer.isNotEmpty()) {
            for (buffered in preHeaderBuffer) {
                val t = buffered.trim()
                if (sawYamlMeta && (t == "---" || t.matches(Regex("^[a-zA-Z_]+\\s*:.*")) || t.startsWith("- "))) {
                    continue
                }
                acceptLine(buffered)
            }
        }

        return heap.sortedByDescending { it.weight }
    }

    private fun parseSingleLine(line: String, sourceTag: String): ImportedLexEntry? {
        // Support tab-separated (Rime standard), `=`, or multi-space separated custom `.txt`
        val parts: List<String> = when {
            '\t' in line -> line.split('\t').map { it.trim() }.filter { it.isNotEmpty() }
            '=' in line -> {
                val idx = line.indexOf('=')
                listOf(line.substring(0, idx).trim(), line.substring(idx + 1).trim())
                    .filter { it.isNotEmpty() }
            }
            else -> {
                val ws = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (ws.size >= 2 && isPureLatinKey(ws[0])) {
                    // e.g. "xy 萧炎" or "nhsj 你好世界"
                    listOf(ws[0], ws.drop(1).joinToString(" "))
                } else if (ws.size >= 2 && ws.drop(1).all { isPinyinToken(it) || it.toIntOrNull() != null }) {
                    // e.g. "你好世界 ni hao shi jie 1000"
                    val weightTail = ws.last().toIntOrNull()
                    if (weightTail != null && ws.size >= 3) {
                        listOf(ws[0], ws.subList(1, ws.size - 1).joinToString(" "), weightTail.toString())
                    } else {
                        listOf(ws[0], ws.drop(1).joinToString(" "))
                    }
                } else {
                    listOf(line)
                }
            }
        }
        if (parts.isEmpty()) return null

        val first = parts[0]
        val second = parts.getOrNull(1)
        val third = parts.getOrNull(2)

        // Format A: `abbrev\texpansion` or `pinyin\tword` (e.g. "xy\t萧炎" or "dz=北京市朝阳区")
        if (second != null && isPureLatinKey(first) && !isPureLatinKey(second)) {
            val cleanCode = first.lowercase().filter { it in 'a'..'z' }
            if (cleanCode.isEmpty()) return null
            val inferredPy = inferPinyinForChinese(second)
            val useAsPinyin = inferredPy.ifEmpty { cleanCode }
            val initials = when {
                cleanCode.length in 2..8 && cleanCode != inferredPy -> cleanCode
                else -> extractInitials(useAsPinyin)
            }
            val weight = third?.toIntOrNull()?.coerceIn(1, 1_000_000) ?: 500
            return ImportedLexEntry(
                word = second,
                pinyin = if (inferredPy.isNotEmpty() && inferredPy != cleanCode) inferredPy else cleanCode,
                initials = initials,
                t9 = QwertyAdjacency.toT9Digits(if (inferredPy.isNotEmpty()) inferredPy else cleanCode),
                weight = weight,
                sourceTag = sourceTag,
            )
        }

        // Format B: Standard Rime `word\tpinyin[\tweight]` (e.g. "你好世界\tni hao shi jie\t1000")
        if (second != null) {
            val rawPyTokens = second.lowercase()
                .split(Regex("[\\s']+"))
                .map { token -> token.filter { it in 'a'..'z' } }
                .filter { it.isNotEmpty() }
            if (rawPyTokens.isEmpty()) return null
            val compactPy = rawPyTokens.joinToString("")
            val initials = if (rawPyTokens.size > 1) {
                rawPyTokens.joinToString("") { it.first().toString() }
            } else {
                extractInitials(compactPy)
            }
            val weight = third?.toIntOrNull()?.coerceIn(1, 1_000_000) ?: 200
            return ImportedLexEntry(
                word = first,
                pinyin = compactPy,
                initials = initials,
                t9 = QwertyAdjacency.toT9Digits(compactPy),
                weight = weight,
                sourceTag = sourceTag,
            )
        }

        // Format C: Single-column Chinese word list (auto-annotate Pinyin & initials from 415 syllables)
        val inferred = inferPinyinForChinese(first)
        if (inferred.isNotEmpty() && first.all { it in '\u4e00'..'\u9fff' }) {
            val initials = extractInitials(inferred)
            return ImportedLexEntry(
                word = first,
                pinyin = inferred,
                initials = initials,
                t9 = QwertyAdjacency.toT9Digits(inferred),
                weight = 300,
                sourceTag = sourceTag,
            )
        }
        return null
    }

    fun inferPinyinForChinese(text: String): String {
        if (text.isBlank()) return ""
        knownPhrasePinyin[text]?.let { return it }
        val parts = ArrayList<String>(text.length)
        for (ch in text) {
            val pronunciations = charToPinyinCandidates[ch] ?: return ""
            // A character-only dictionary cannot safely decide a polyphonic reading.
            if (pronunciations.size != 1) return ""
            parts.add(pronunciations.first())
        }
        return parts.joinToString("")
    }

    fun inferInitialsForChinese(text: String): String {
        val inferredPinyin = inferPinyinForChinese(text)
        return if (inferredPinyin.isEmpty()) "" else extractInitials(inferredPinyin)
    }

    fun extractInitials(compactPinyin: String): String {
        val sb = StringBuilder()
        var idx = 0
        while (idx < compactPinyin.length) {
            val match = FullPinyinSyllables.allSyllablesSorted.firstOrNull { compactPinyin.startsWith(it, idx) }
            if (match != null) {
                sb.append(match[0])
                idx += match.length
            } else {
                sb.append(compactPinyin[idx])
                idx += 1
            }
        }
        return sb.toString()
    }

    fun toRimeYaml(entries: List<ImportedLexEntry>, dictName: String = "zhijian_personal"): String = buildString {
        appendLine("# Rime dictionary")
        appendLine("# encoding: utf-8")
        appendLine("---")
        appendLine("name: $dictName")
        appendLine("version: \"1.0\"")
        appendLine("sort: by_weight")
        appendLine("...")
        for (e in entries) {
            append(e.word)
            append('\t')
            append(e.pinyin)
            append('\t')
            appendLine(e.weight)
        }
    }

    private fun isPureLatinKey(s: String): Boolean =
        s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' }

    private fun isPinyinToken(s: String): Boolean {
        val clean = s.lowercase().replace("'", "")
        return clean.isNotEmpty() && clean.all { it in 'a'..'z' }
    }
}
