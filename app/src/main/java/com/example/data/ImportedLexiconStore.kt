package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.engine.ImportedLexEntry
import com.example.engine.ImportedLexiconIndex
import com.example.engine.QwertyAdjacency
import com.example.engine.RimeDictParser
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StarterDictPack(
    val id: String,
    val title: String,
    val subtitle: String,
    val sourceTag: String,
    val rawYaml: String,
)

data class RimeIceSyncMeta(
    val lastSyncedAt: Long = 0L,
    val syncedTableIds: Set<String> = emptySet(),
    val lastMirror: String = "",
    val lastEntryCount: Int = 0,
)

/**
 * Local TSV-backed storage for imported Rime `.dict.yaml` / `.txt` lexicons,
 * official `iDvel/rime-ice` synced tables, and one-tap starter packs.
 * Shared live between MainViewModel and ZhiJianInputMethodService.
 */
class ImportedLexiconStore(context: Context) {

    private val appContext = context.applicationContext
    private val lexFile = File(appContext.filesDir, FILE_NAME)
    private val metaPrefs: SharedPreferences =
        appContext.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)

    // App and IME own separate store instances but share one process and backing file.
    private val lock = PROCESS_LOCK
    private var loadedRevision = -1L

    private val _index = MutableStateFlow(ImportedLexiconIndex.EMPTY)
    val index: StateFlow<ImportedLexiconIndex> = _index.asStateFlow()

    private val _installedPacks = MutableStateFlow<Set<String>>(emptySet())
    val installedPacks: StateFlow<Set<String>> = _installedPacks.asStateFlow()

    private val _rimeIceMeta = MutableStateFlow(readRimeIceMetaLocked())
    val rimeIceMeta: StateFlow<RimeIceSyncMeta> = _rimeIceMeta.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_REVISION) {
            reloadIfRevisionChanged()
        }
    }

    init {
        seedStarterIfFirstRun()
        reloadIfRevisionChanged()
        metaPrefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun getSnapshot(): ImportedLexiconIndex = _index.value

    fun reloadFromDisk() {
        synchronized(lock) {
            reloadFromDiskLocked()
        }
    }

    /** Must be called while holding the process-wide lock. */
    private fun reloadFromDiskLocked() {
        recoverLexiconFilesLocked()
        loadedRevision = metaPrefs.getLong(KEY_REVISION, 0L)
        _installedPacks.value = metaPrefs.getStringSet(KEY_PACKS, emptySet()).orEmpty().toSet()
        _rimeIceMeta.value = readRimeIceMetaLocked()
        _index.value = if (lexFile.exists()) {
            parseTsvFile(lexFile)
        } else {
            ImportedLexiconIndex.EMPTY
        }
    }

    private fun readRimeIceMetaLocked(): RimeIceSyncMeta = RimeIceSyncMeta(
        lastSyncedAt = metaPrefs.getLong(KEY_RIME_SYNC_AT, 0L),
        syncedTableIds = metaPrefs.getStringSet(KEY_RIME_TABLES, emptySet()).orEmpty().toSet(),
        lastMirror = metaPrefs.getString(KEY_RIME_MIRROR, "").orEmpty(),
        lastEntryCount = metaPrefs.getInt(KEY_RIME_COUNT, 0),
    )

    private fun reloadIfRevisionChanged() {
        synchronized(lock) {
            val rev = metaPrefs.getLong(KEY_REVISION, 0L)
            if (rev != loadedRevision) {
                reloadFromDisk()
            }
        }
    }

    fun importRawText(rawContent: String, sourceTag: String = "导入词库"): Int {
        val parsed = RimeDictParser.parse(rawContent, sourceTag = sourceTag)
        if (parsed.isEmpty()) return 0
        mergeEntries(parsed)
        return parsed.size
    }

    fun applyRimeIceSync(
        entries: List<ImportedLexEntry>,
        summary: RimeIceSyncSummary,
    ): Int {
        if (entries.isEmpty()) return 0
        synchronized(lock) {
            reloadFromDiskLocked()
            val syncedTags = summary.syncedTables.mapTo(HashSet()) { it.sourceTag }
            // Keep existing non-overlapping entries (e.g., personal txt/packs) and replace refreshed rime-ice tags cleanly
            val retained = _index.value.entries.filterNot { it.sourceTag in syncedTags }
            val map = LinkedHashMap<String, ImportedLexEntry>(retained.size + entries.size)
            for (e in retained) {
                map["${e.pinyin}\u0000${e.word}"] = e
            }
            for (e in entries) {
                val k = "${e.pinyin}\u0000${e.word}"
                val prev = map[k]
                map[k] = if (prev != null && prev.weight > e.weight) prev else e
            }
            val merged = map.values
                .sortedByDescending { it.weight }
                .take(MAX_STORED_ENTRIES)

            val meta = RimeIceSyncMeta(
                lastSyncedAt = summary.syncedAtMillis,
                syncedTableIds = summary.syncedTables.mapTo(HashSet()) { it.id },
                lastMirror = summary.usedMirror,
                lastEntryCount = entries.size,
            )
            writeEntriesLocked(merged) { editor ->
                editor.putLong(KEY_RIME_SYNC_AT, meta.lastSyncedAt)
                    .putStringSet(KEY_RIME_TABLES, meta.syncedTableIds)
                    .putString(KEY_RIME_MIRROR, meta.lastMirror)
                    .putInt(KEY_RIME_COUNT, meta.lastEntryCount)
            }
            _rimeIceMeta.value = meta
        }
        return entries.size
    }

    fun installStarterPack(pack: StarterDictPack): Int {
        val parsed = RimeDictParser.parse(pack.rawYaml, sourceTag = pack.sourceTag)
        if (parsed.isEmpty()) return 0
        synchronized(lock) {
            reloadFromDiskLocked()
            val nextPacks = _installedPacks.value + pack.id
            mergeEntriesLocked(parsed) { editor ->
                editor.putStringSet(KEY_PACKS, nextPacks)
            }
            _installedPacks.value = nextPacks
        }
        return parsed.size
    }

    fun removeSourceTag(sourceTag: String, packId: String? = null) {
        synchronized(lock) {
            reloadFromDiskLocked()
            val remaining = _index.value.entries.filterNot { it.sourceTag == sourceTag }
            val nextPacks = packId?.let { _installedPacks.value - it }
            writeEntriesLocked(remaining) { editor ->
                if (nextPacks != null) editor.putStringSet(KEY_PACKS, nextPacks)
            }
            if (nextPacks != null) _installedPacks.value = nextPacks
        }
    }

    fun removeEntry(pinyin: String, word: String) {
        synchronized(lock) {
            reloadFromDiskLocked()
            val remaining = _index.value.entries.filterNot { it.pinyin == pinyin && it.word == word }
            writeEntriesLocked(remaining)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            reloadFromDiskLocked()
            if (lexFile.exists()) lexFile.delete()
            File(lexFile.parentFile, "$FILE_NAME.tmp").delete()
            File(lexFile.parentFile, "$FILE_NAME.bak").delete()
            val nextRev = metaPrefs.getLong(KEY_REVISION, 0L) + 1L
            loadedRevision = nextRev
            metaPrefs.edit()
                .putLong(KEY_REVISION, nextRev)
                .putStringSet(KEY_PACKS, emptySet())
                .putLong(KEY_RIME_SYNC_AT, 0L)
                .putStringSet(KEY_RIME_TABLES, emptySet())
                .putString(KEY_RIME_MIRROR, "")
                .putInt(KEY_RIME_COUNT, 0)
                .putBoolean(KEY_SEEDED, true)
                .apply()
            _installedPacks.value = emptySet()
            _rimeIceMeta.value = RimeIceSyncMeta()
            _index.value = ImportedLexiconIndex.EMPTY
        }
    }

    fun exportAsRimeYaml(): String =
        RimeDictParser.toRimeYaml(_index.value.entries, dictName = "zhijian_custom_export")

    private fun mergeEntries(incoming: List<ImportedLexEntry>) {
        synchronized(lock) {
            reloadFromDiskLocked()
            mergeEntriesLocked(incoming)
        }
    }

    /** Must be called while holding the process-wide lock. */
    private fun mergeEntriesLocked(
        incoming: List<ImportedLexEntry>,
        updateMetadata: (SharedPreferences.Editor) -> Unit = {},
    ) {
        val map = LinkedHashMap<String, ImportedLexEntry>(_index.value.size + incoming.size)
        for (e in _index.value.entries) {
            map["${e.pinyin}\u0000${e.word}"] = e
        }
        for (e in incoming) {
            val k = "${e.pinyin}\u0000${e.word}"
            val prev = map[k]
            map[k] = if (prev != null && prev.weight > e.weight) prev else e
        }
        val merged = map.values
            .sortedByDescending { it.weight }
            .take(MAX_STORED_ENTRIES)
        writeEntriesLocked(merged, updateMetadata)
    }

    /**
     * Recover an interrupted replacement before reading or writing the lexicon.
     * A backup is authoritative only when the primary file is absent. If the
     * primary exists, the replacement completed and the backup is stale.
     */
    private fun recoverLexiconFilesLocked() {
        val backupFile = File(lexFile.parentFile, "$FILE_NAME.bak")
        val tmpFile = File(lexFile.parentFile, "$FILE_NAME.tmp")
        if (!lexFile.exists() && backupFile.exists() && !backupFile.renameTo(lexFile)) {
            throw IOException("Unable to restore imported lexicon backup")
        }
        if (lexFile.exists() && backupFile.exists() && !backupFile.delete()) {
            Log.w(TAG, "Unable to remove stale imported lexicon backup")
        }
        if (tmpFile.exists() && !tmpFile.delete()) {
            Log.w(TAG, "Unable to remove stale imported lexicon temporary file")
        }
    }

    private fun writeEntriesLocked(
        entries: List<ImportedLexEntry>,
        updateMetadata: (SharedPreferences.Editor) -> Unit = {},
    ) {
        recoverLexiconFilesLocked()
        val tmpFile = File(lexFile.parentFile, "$FILE_NAME.tmp")
        val backupFile = File(lexFile.parentFile, "$FILE_NAME.bak")

        FileOutputStream(tmpFile).use { output ->
            val writer = BufferedWriter(OutputStreamWriter(output, Charsets.UTF_8), 32 * 1024)
            for (e in entries) {
                val cleanWord = e.word.replace("\t", " ").replace("\n", "")
                val cleanSrc = e.sourceTag.replace("\t", " ").replace("\n", "")
                writer.write(cleanWord)
                writer.write("\t")
                writer.write(e.pinyin)
                writer.write("\t")
                writer.write(e.initials)
                writer.write("\t")
                writer.write(e.t9)
                writer.write("\t")
                writer.write(e.weight.toString())
                writer.write("\t")
                writer.write(cleanSrc)
                writer.write("\n")
            }
            writer.flush()
            output.fd.sync()
        }

        val hadPreviousFile = lexFile.exists()
        if (hadPreviousFile && !lexFile.renameTo(backupFile)) {
            tmpFile.delete()
            throw IOException("Unable to preserve previous imported lexicon")
        }
        if (!tmpFile.renameTo(lexFile)) {
            if (hadPreviousFile && backupFile.exists() && !backupFile.renameTo(lexFile)) {
                throw IOException("Lexicon replacement failed and backup restoration failed")
            }
            throw IOException("Unable to install new imported lexicon")
        }
        if (backupFile.exists() && !backupFile.delete()) {
            Log.w(TAG, "Unable to remove replaced imported lexicon backup")
        }

        val nextRev = metaPrefs.getLong(KEY_REVISION, 0L) + 1L
        loadedRevision = nextRev
        metaPrefs.edit().apply {
            updateMetadata(this)
            putLong(KEY_REVISION, nextRev)
        }.apply()
        _index.value = ImportedLexiconIndex.fromEntries(entries)
    }

    private fun parseTsvFile(file: File): ImportedLexiconIndex {
        val entries = ArrayList<ImportedLexEntry>()
        file.forEachLine(Charsets.UTF_8) { line ->
            if (line.isBlank()) return@forEachLine
            val cols = line.split('\t')
            if (cols.size >= 5) {
                val word = cols[0]
                val py = cols[1]
                val initials = cols[2]
                val t9 = cols[3].ifEmpty { QwertyAdjacency.toT9Digits(py) }
                val weight = cols[4].toIntOrNull() ?: 100
                val src = cols.getOrElse(5) { "导入词库" }
                if (word.isNotEmpty() && py.isNotEmpty()) {
                    entries.add(ImportedLexEntry(word, py, initials, t9, weight, src))
                }
            }
        }
        return ImportedLexiconIndex.fromEntries(entries)
    }

    private fun seedStarterIfFirstRun() {
        if (metaPrefs.getBoolean(KEY_SEEDED, false)) return
        synchronized(lock) {
            if (metaPrefs.getBoolean(KEY_SEEDED, false)) return
            recoverLexiconFilesLocked()
            val existingEntries = if (lexFile.exists()) {
                parseTsvFile(lexFile).entries.filterNot { it.sourceTag == "雾凇底座" }
            } else {
                emptyList()
            }
            val bundledEntries = readBundledAssetEntries()
            if (bundledEntries.isNotEmpty()) {
                val merged = if (existingEntries.isEmpty()) {
                    bundledEntries
                } else {
                    val map = LinkedHashMap<String, ImportedLexEntry>(bundledEntries.size + existingEntries.size)
                    for (e in bundledEntries) {
                        map["${e.pinyin}\u0000${e.word}"] = e
                    }
                    for (e in existingEntries) {
                        val k = "${e.pinyin}\u0000${e.word}"
                        val prev = map[k]
                        map[k] = if (prev != null && prev.weight > e.weight) prev else e
                    }
                    map.values.sortedByDescending { it.weight }.take(MAX_STORED_ENTRIES)
                }
                metaPrefs.edit()
                    .putBoolean(KEY_SEEDED, true)
                    .putStringSet(KEY_PACKS, metaPrefs.getStringSet(KEY_PACKS, emptySet()).orEmpty() + "rime_ice_base")
                    .apply()
                _installedPacks.value = metaPrefs.getStringSet(KEY_PACKS, emptySet()).orEmpty().toSet()
                writeEntriesLocked(merged)
            } else {
                val defaultPack = starterPacks.first()
                val parsed = RimeDictParser.parse(defaultPack.rawYaml, sourceTag = defaultPack.sourceTag)
                metaPrefs.edit()
                    .putBoolean(KEY_SEEDED, true)
                    .putStringSet(KEY_PACKS, setOf(defaultPack.id))
                    .apply()
                _installedPacks.value = setOf(defaultPack.id)
                writeEntriesLocked(parsed)
            }
        }
    }

    private fun readBundledAssetEntries(): List<ImportedLexEntry> {
        val candidateNames = listOf(BUNDLED_ASSET_PLAIN, BUNDLED_ASSET_GZ)
        var lastError: Exception? = null
        for (assetName in candidateNames) {
            try {
                appContext.assets.open(assetName).use { rawStream ->
                    val buffered = BufferedInputStream(rawStream, 32 * 1024)
                    buffered.mark(2)
                    val b0 = buffered.read()
                    val b1 = buffered.read()
                    buffered.reset()
                    val isGzip = (b0 == 0x1f && b1 == 0x8b)
                    val input = if (isGzip) GZIPInputStream(buffered) else buffered
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8), 32 * 1024).use { reader ->
                        val list = ArrayList<ImportedLexEntry>(46_000)
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) continue
                            val cols = line.split('\t')
                            if (cols.size >= 5) {
                                val word = cols[0]
                                val py = cols[1]
                                val initials = cols[2]
                                val t9 = cols[3].ifEmpty { QwertyAdjacency.toT9Digits(py) }
                                val weight = cols[4].toIntOrNull() ?: 100
                                val src = cols.getOrElse(5) { "内置词库" }
                                if (word.isNotEmpty() && py.isNotEmpty()) {
                                    list.add(ImportedLexEntry(word, py, initials, t9, weight, src))
                                }
                            }
                        }
                        if (list.isNotEmpty()) return list
                    }
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) {
            Log.w(TAG, "Failed to load bundled lexicon asset", lastError)
        }
        return emptyList()
    }

    companion object {
        private val PROCESS_LOCK = Any()

        private const val TAG = "ImportedLexiconStore"
        private const val FILE_NAME = "zhijian_imported_lexicon.tsv"
        // AGP/AAPT2 decompresses .gz assets and strips the .gz suffix during mergeAssets.
        private const val BUNDLED_ASSET_PLAIN = "bundled_lexicon.tsv"
        private const val BUNDLED_ASSET_GZ = "bundled_lexicon.tsv.gz"
        private const val META_PREFS = "zhijian_imported_meta"
        private const val KEY_REVISION = "rev"
        private const val KEY_PACKS = "packs"
        private const val KEY_SEEDED = "seeded_v2_bundled"
        private const val KEY_RIME_SYNC_AT = "rime_sync_at"
        private const val KEY_RIME_TABLES = "rime_tables"
        private const val KEY_RIME_MIRROR = "rime_mirror"
        private const val KEY_RIME_COUNT = "rime_count"
        private const val MAX_STORED_ENTRIES = 100_000

        val starterPacks: List<StarterDictPack> = listOf(
            StarterDictPack(
                id = "rime_ice_base",
                title = "雾凇离线精选底座",
                subtitle = "常用成语、高频表达、城市地名（可直接离线用，也支持上方在线同步完整雾凇）",
                sourceTag = "雾凇底座",
                rawYaml = """
                    ---
                    name: rime_ice_starter
                    version: "1.0"
                    ...
                    你好世界	ni hao shi jie	1200
                    一帆风顺	yi fan feng shun	900
                    心想事成	xin xiang shi cheng	900
                    万事如意	wan shi ru yi	900
                    脚踏实地	jiao ta shi di	850
                    不可思议	bu ke si yi	850
                    莫名其妙	mo ming qi miao	850
                    理所当然	li suo dang ran	850
                    风和日丽	feng he ri li	800
                    雪中送炭	xue zhong song tan	800
                    一如既往	yi ru ji wang	820
                    不知所措	bu zhi suo cuo	800
                    全力以赴	quan li yi fu	840
                    顺其自然	shun qi zi ran	840
                    名副其实	ming fu qi shi	800
                    恍然大悟	huang ran da wu	800
                    迫不及待	po bu ji dai	820
                    显而易见	xian er yi jian	800
                    无论如何	wu lun ru he	850
                    与此同时	yu ci tong shi	860
                    不仅如此	bu jin ru ci	850
                    总而言之	zong er yan zhi	840
                    换句话说	huan ju hua shuo	840
                    实话实说	shi hua shi shuo	840
                    毫无疑问	hao wu yi wen	840
                    从头到尾	cong tou dao wei	820
                    一举两得	yi ju liang de	820
                    得不偿失	de bu chang shi	810
                    水落石出	shui luo shi chu	810
                    画蛇添足	hua she tian zu	800
                    半途而废	ban tu er fei	800
                    坚持不懈	jian chi bu xie	830
                    精益求精	jing yi qiu jing	830
                    自强不息	zi qiang bu xi	820
                    实事求是	shi shi qiu shi	840
                    循序渐进	xun xu jian jin	820
                    游刃有余	you ren you yu	810
                    举一反三	ju yi fan san	810
                    融会贯通	rong hui guan tong	810
                    不可或缺	bu ke huo que	820
                    微不足道	wei bu zu dao	800
                    琳琅满目	lin lang man mu	790
                    美轮美奂	mei lun mei huan	790
                    流连忘返	liu lian wang fan	800
                    应接不暇	ying jie bu xia	790
                    人山人海	ren shan ren hai	820
                    喜出望外	xi chu wang wai	800
                    喜闻乐见	xi wen le jian	800
                    众望所归	zhong wang suo gui	790
                    大势所趋	da shi suo qu	800
                    脱颖而出	tuo ying er chu	810
                    一见钟情	yi jian zhong qing	810
                    不约而同	bu yue er tong	810
                    心照不宣	xin zhao bu xuan	800
                    同甘共苦	tong gan gong ku	800
                    相濡以沫	xiang ru yi mo	800
                    身体健康	shen ti jian kang	880
                    工作顺利	gong zuo shun li	880
                    财源滚滚	cai yuan gun gun	850
                    新春快乐	xin chun kuai le	860
                    周末愉快	zhou mo yu kuai	860
                    早点休息	zao dian xiu xi	880
                    注意保暖	zhu yi bao nuan	860
                    一路平安	yi lu ping an	860
                    慢慢吃	man man chi	850
                    不客气	bu ke qi	880
                    不好意思	bu hao yi si	900
                    打扰一下	da rao yi xia	870
                    麻烦你了	ma fan ni le	870
                    非常感谢	fei chang gan xie	890
                    随时联系	sui shi lian xi	860
                    保持联系	bao chi lian xi	860
                    人工智能	ren gong zhi neng	920
                    机器学习	ji qi xue xi	880
                    大语言模型	da yu yan mo xing	880
                    开源社区	kai yuan she qu	860
                    输入法	shu ru fa	920
                    雾凇拼音	wu song pin yin	960
                    哈尔滨	ha er bin	900
                    乌鲁木齐	wu lu mu qi	850
                    呼和浩特	hu he hao te	850
                    石家庄	shi jia zhuang	880
                    张家界	zhang jia jie	850
                    景德镇	jing de zhen	850
                    秦皇岛	qin huang dao	850
                    阿勒泰	a le tai	850
                    香格里拉	xiang ge li la	850
                    三亚	san ya	880
                    丽江	li jiang	880
                    大理	da li	880
                    成都	cheng du	900
                    重庆	chong qing	900
                    杭州	hang zhou	900
                    苏州	su zhou	900
                    南京	nan jing	900
                    武汉	wu han	900
                    长沙	chang sha	900
                    厦门	xia men	900
                    青岛	qing dao	900
                """.trimIndent(),
            ),
            StarterDictPack(
                id = "novel_xianxia",
                title = "小说码字 & 玄幻专词",
                subtitle = "主角人名、修仙境界、网文高频动作词（首字母秒出）",
                sourceTag = "小说专词",
                rawYaml = """
                    ---
                    name: novel_xianxia
                    version: "1.0"
                    ...
                    萧炎	xiao yan	1100
                    唐三	tang san	1100
                    韩立	han li	1100
                    叶凡	ye fan	1100
                    灵气复苏	ling qi fu su	950
                    护山大阵	hu shan da zhen	900
                    传音玉简	chuan yin yu jian	900
                    绝世强者	jue shi qiang zhe	900
                    天骄争霸	tian jiao zheng ba	860
                    大道法则	da dao fa ze	880
                    筑基期	zhu ji qi	920
                    金丹期	jin dan qi	920
                    元婴期	yuan ying qi	920
                    化神期	hua shen qi	920
                    渡劫飞升	du jie fei sheng	900
                    神识扫过	shen shi sao guo	880
                    倒吸一口凉气	dao xi yi kou liang qi	950
                    瞳孔骤缩	tong kong zhou suo	900
                    面无表情	mian wu biao qing	900
                    负手而立	fu shou er li	880
                """.trimIndent(),
            ),
            StarterDictPack(
                id = "work_dev_gaming",
                title = "职场研发 & 游戏黑话",
                subtitle = "排期评审、联调发版、开黑战术沟通缩写词",
                sourceTag = "职场游戏",
                rawYaml = """
                    ---
                    name: work_dev_gaming
                    version: "1.0"
                    ...
                    项目排期	xiang mu pai qi	950
                    需求评审	xu qiu ping shen	950
                    代码审查	dai ma shen cha	950
                    接口联调	jie kou lian tiao	950
                    灰度发布	hui du fa bu	920
                    版本回滚	ban ben hui gun	920
                    技术方案	ji shu fang an	950
                    数据复盘	shu ju fu pan	940
                    测试环境	ce shi huan jing	930
                    线上排查	xian shang pai cha	930
                    打野支援	da ye zhi yuan	900
                    高地推进	gao di tui jin	900
                    注意草丛	zhu yi cao cong	900
                    先开龙	xian kai long	900
                """.trimIndent(),
            ),
        )
    }
}
