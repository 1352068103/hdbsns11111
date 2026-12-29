package com.example.data

import kotlinx.coroutines.flow.Flow

class DictionaryRepository(
    private val phraseDao: CustomPhraseDao,
    private val logDao: CorrectionLogDao,
) {
    val phrases: Flow<List<CustomPhraseEntity>> = phraseDao.observeAll()
    val correctionLogs: Flow<List<CorrectionLogEntity>> = logDao.observeRecent()

    suspend fun getShortcutsSnapshot(): Map<String, String> {
        return phraseDao.getAllSnapshot().associate { it.shortcut.lowercase() to it.expansion }
    }

    suspend fun seedStarterPhrasesIfEmpty() {
        if (phraseDao.count() == 0) {
            phraseDao.insert(
                CustomPhraseEntity(
                    shortcut = "hw",
                    expansion = "你好呀，我马上回复你！",
                    note = "快速问候",
                ),
            )
            phraseDao.insert(
                CustomPhraseEntity(
                    shortcut = "dz",
                    expansion = "北京市朝阳区望京街道",
                    note = "常用地址示例",
                ),
            )
            phraseDao.insert(
                CustomPhraseEntity(
                    shortcut = "sd",
                    expansion = "收到，没问题，辛苦了！",
                    note = "工作回复",
                ),
            )
        }
    }

    suspend fun addPhrase(shortcut: String, expansion: String, note: String) {
        val cleanShortcut = shortcut.trim().lowercase()
        val cleanExpansion = expansion.trim()
        if (cleanShortcut.isEmpty() || cleanExpansion.isEmpty()) return
        phraseDao.insert(
            CustomPhraseEntity(
                shortcut = cleanShortcut,
                expansion = cleanExpansion,
                note = note.trim(),
            ),
        )
    }

    suspend fun deletePhrase(id: Long) = phraseDao.deleteById(id)

    suspend fun logCorrection(
        originalInput: String,
        correctedText: String,
        source: String,
        reason: String,
    ) {
        if (originalInput.isBlank() || correctedText.isBlank() || originalInput == correctedText) return
        logDao.insert(
            CorrectionLogEntity(
                originalInput = originalInput,
                correctedText = correctedText,
                source = source,
                reason = reason,
            ),
        )
    }

    suspend fun deleteLog(id: Long) = logDao.deleteById(id)

    suspend fun clearLogs() = logDao.clearAll()
}
