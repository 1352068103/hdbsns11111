package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.engine.TypingPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared preferences repository accessible from both MainActivity/ViewModel and
 * ZhiJianInputMethodService so settings update live across the app and system keyboard.
 */
class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("zhijian_prefs", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _typingPrefs = MutableStateFlow(readTypingPrefs())
    val typingPrefs: StateFlow<TypingPreferences> = _typingPrefs.asStateFlow()

    private val _preferT9 = MutableStateFlow(prefs.getBoolean(KEY_PREFER_T9, false))
    val preferT9: StateFlow<Boolean> = _preferT9.asStateFlow()

    private val _aiProvider = MutableStateFlow(readAiProvider())
    val aiProvider: StateFlow<AiProvider> = _aiProvider.asStateFlow()

    private val _savedKeyGroups = MutableStateFlow(loadSavedKeyGroups())
    val savedKeyGroups: StateFlow<Set<String>> = _savedKeyGroups.asStateFlow()

    private val _customModels = MutableStateFlow(loadCustomModels())
    val customModels: StateFlow<Map<String, String>> = _customModels.asStateFlow()

    fun readThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun readAiProvider(): AiProvider {
        val raw = prefs.getString(KEY_AI_PROVIDER, AiProvider.DEEPSEEK.name)
        return AiProvider.entries.firstOrNull { it.name == raw } ?: AiProvider.DEEPSEEK
    }

    fun setAiProvider(provider: AiProvider) {
        prefs.edit().putString(KEY_AI_PROVIDER, provider.name).apply()
        _aiProvider.value = provider
    }

    fun readApiKey(provider: AiProvider): String {
        val encrypted = prefs.getString(apiKeyPrefName(provider.keyGroup), null)
        return LocalSecretCipher.decrypt(encrypted).trim()
    }

    fun hasApiKey(provider: AiProvider): Boolean =
        provider.keyGroup in _savedKeyGroups.value

    fun saveApiKey(provider: AiProvider, rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey(provider)
            return true
        }
        val encrypted = LocalSecretCipher.encrypt(trimmed) ?: return false
        prefs.edit().putString(apiKeyPrefName(provider.keyGroup), encrypted).apply()
        _savedKeyGroups.value = loadSavedKeyGroups()
        return true
    }

    fun clearApiKey(provider: AiProvider) {
        prefs.edit().remove(apiKeyPrefName(provider.keyGroup)).apply()
        _savedKeyGroups.value = loadSavedKeyGroups()
    }

    private fun loadSavedKeyGroups(): Set<String> {
        val staleKeys = mutableListOf<String>()
        val validGroups = AiProvider.entries
            .map { it.keyGroup }
            .distinct()
            .filter { group ->
                val prefKey = apiKeyPrefName(group)
                val raw = prefs.getString(prefKey, null)
                if (raw.isNullOrBlank()) {
                    false
                } else if (LocalSecretCipher.decrypt(raw).isNotBlank()) {
                    true
                } else {
                    staleKeys.add(prefKey)
                    false
                }
            }
            .toSet()
        if (staleKeys.isNotEmpty()) {
            prefs.edit().apply {
                staleKeys.forEach { remove(it) }
            }.apply()
        }
        return validGroups
    }

    fun readModelName(provider: AiProvider): String =
        prefs.getString(customModelPrefName(provider.name), null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: provider.modelName

    fun setCustomModel(provider: AiProvider, modelId: String?) {
        val trimmed = modelId?.trim().orEmpty()
        val key = customModelPrefName(provider.name)
        if (trimmed.isEmpty() || trimmed == provider.modelName) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, trimmed).apply()
        }
        _customModels.value = loadCustomModels()
    }

    private fun loadCustomModels(): Map<String, String> =
        AiProvider.entries.mapNotNull { provider ->
            val value = prefs.getString(customModelPrefName(provider.name), null)?.trim()
            if (value.isNullOrEmpty()) null else provider.name to value
        }.toMap()

    private fun customModelPrefName(providerName: String): String =
        "$KEY_CUSTOM_MODEL_PREFIX$providerName"

    private fun apiKeyPrefName(keyGroup: String): String = "$KEY_API_KEY_PREFIX$keyGroup"

    fun readTypingPrefs(): TypingPreferences = TypingPreferences(
        fuzzyPinyin = prefs.getBoolean(KEY_FUZZY_PINYIN, true),
        neighborTypoFix = prefs.getBoolean(KEY_NEIGHBOR_FIX, true),
        smartSpace = prefs.getBoolean(KEY_SMART_SPACE, true),
        hapticFeedback = prefs.getBoolean(KEY_HAPTIC, true),
        keyPopup = prefs.getBoolean(KEY_KEY_POPUP, true),
        showNumberRow = prefs.getBoolean(KEY_NUMBER_ROW, false),
        keyHeightScale = prefs.getFloat(KEY_HEIGHT_SCALE, 1.0f).coerceIn(0.85f, 1.30f),
        keyWidthScale = prefs.getFloat(KEY_WIDTH_SCALE, 1.12f).coerceIn(0.90f, 1.30f),
        keySpacingScale = prefs.getFloat(KEY_SPACING_SCALE, 1.0f).coerceIn(0.60f, 1.60f),
    )

    fun updateTypingPrefs(transform: (TypingPreferences) -> TypingPreferences) {
        val next = transform(_typingPrefs.value)
        prefs.edit()
            .putBoolean(KEY_FUZZY_PINYIN, next.fuzzyPinyin)
            .putBoolean(KEY_NEIGHBOR_FIX, next.neighborTypoFix)
            .putBoolean(KEY_SMART_SPACE, next.smartSpace)
            .putBoolean(KEY_HAPTIC, next.hapticFeedback)
            .putBoolean(KEY_KEY_POPUP, next.keyPopup)
            .putBoolean(KEY_NUMBER_ROW, next.showNumberRow)
            .putFloat(KEY_HEIGHT_SCALE, next.keyHeightScale)
            .putFloat(KEY_WIDTH_SCALE, next.keyWidthScale.coerceIn(0.90f, 1.30f))
            .putFloat(KEY_SPACING_SCALE, next.keySpacingScale.coerceIn(0.60f, 1.60f))
            .apply()
        _typingPrefs.value = next
    }

    fun readPreferT9(): Boolean = prefs.getBoolean(KEY_PREFER_T9, false)

    fun setPreferT9(t9: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_T9, t9).apply()
        _preferT9.value = t9
    }

    companion object {
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_API_KEY_PREFIX = "enc_api_key_"
        private const val KEY_CUSTOM_MODEL_PREFIX = "custom_model_"
        private const val KEY_FUZZY_PINYIN = "fuzzy_pinyin"
        private const val KEY_NEIGHBOR_FIX = "neighbor_fix"
        private const val KEY_SMART_SPACE = "smart_space"
        private const val KEY_HAPTIC = "haptic_feedback"
        private const val KEY_KEY_POPUP = "key_popup"
        private const val KEY_NUMBER_ROW = "show_number_row"
        private const val KEY_HEIGHT_SCALE = "key_height_scale"
        private const val KEY_WIDTH_SCALE = "key_width_scale"
        private const val KEY_SPACING_SCALE = "key_spacing_scale"
        private const val KEY_PREFER_T9 = "prefer_t9"
    }
}
