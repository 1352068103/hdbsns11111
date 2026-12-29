package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiCorrectionChange(
    val wrong: String,
    val right: String,
    val reason: String,
)

data class AiCorrectionResult(
    val originalText: String,
    val correctedText: String,
    val hasChanges: Boolean,
    val explanation: String,
    val changes: List<AiCorrectionChange>,
    val suggestions: List<String>,
)

data class AiPredictionResult(
    val continuations: List<String>,
    val toneRewrites: List<String>,
)

sealed interface AiTaskState<out T> {
    data object Idle : AiTaskState<Nothing>
    data object Loading : AiTaskState<Nothing>
    data class Success<T>(val data: T) : AiTaskState<T>
    data class Error(val message: String) : AiTaskState<Nothing>
}

interface AiRepository {
    suspend fun correctText(text: String): AiCorrectionResult
    suspend fun predictContinuations(text: String): AiPredictionResult
}

/**
 * Firebase AI Logic implementation using Gemini models with explicit ThinkingConfig,
 * streaming structured JSON output, and automatic transient failover.
 */
class FirebaseAiRepository : AiRepository {

    private val correctionSchema = Schema.obj(
        properties = mapOf(
            "correctedText" to Schema.string(description = "The corrected sentence keeping original meaning and natural tone"),
            "hasChanges" to Schema.boolean(description = "True if any typo, homophone error, punctuation, or grammar issue was fixed"),
            "explanation" to Schema.string(description = "Brief friendly Chinese explanation summarizing what was fixed"),
            "changes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "wrong" to Schema.string(description = "Original erroneous fragment"),
                        "right" to Schema.string(description = "Corrected fragment"),
                        "reason" to Schema.string(description = "Short Chinese reason e.g. 同音字, 颠倒手滑, 漏字, 拼写错误"),
                    ),
                ),
                description = "List of individual corrections made",
            ),
            "suggestions" to Schema.array(
                items = Schema.string(),
                description = "2 to 4 short natural Chinese/English next-phrase continuations",
            ),
        ),
    )

    private val predictionSchema = Schema.obj(
        properties = mapOf(
            "continuations" to Schema.array(
                items = Schema.string(),
                description = "4 to 5 concise natural follow-up phrases or short sentences that continue the user input",
            ),
            "toneRewrites" to Schema.array(
                items = Schema.string(),
                description = "2 polished complete rewrites of the input (e.g. polite/workplace, casual/friendly)",
            ),
        ),
    )

    private val correctionSystemInstruction = content {
        text(
            "你是「智键输入法」的实时 AI 纠错引擎。用户通常在手机上快速盲打，容易出现：" +
                "1. 中文同音错别字（如“在/再”、“的/得/地”、“既/即”、“按时/按事”）；" +
                "2. 拼音或英文邻键手滑、字母颠倒、漏字、多打重复字；" +
                "3. 口语语病或缺失标点。" +
                "请用最精准、自然、不过度改写原意的方式完成纠错，并给出简短中文解释与后续联想短语。",
        )
    }

    private val predictionSystemInstruction = content {
        text(
            "你是「智键输入法」的智能联想与润色引擎。请根据用户已输入的内容，" +
                "预测 4~5 条自然、简短、可以直接接在后面的续写短语（不要重复用户输入前半句），" +
                "并提供 2 条更顺滑或不同语气的整句表达。",
        )
    }

    private val primaryCorrectionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            systemInstruction = correctionSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = correctionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
        )
    }

    private val fallbackCorrectionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            systemInstruction = correctionSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = correctionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
        )
    }

    private val primaryPredictionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            systemInstruction = predictionSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = predictionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
        )
    }

    private val fallbackPredictionModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            systemInstruction = predictionSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = predictionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    override suspend fun correctText(text: String): AiCorrectionResult {
        val jsonString = runWithFallback(
            primary = primaryCorrectionModel,
            fallback = fallbackCorrectionModel,
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream("请检查并纠正这段输入内容：\n$text").collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI 返回了空结果，请重试。")
        }

        val json = JSONObject(jsonString)
        val correctedText = json.optString("correctedText", text)
        val hasChanges = json.optBoolean("hasChanges", correctedText != text)
        val explanation = json.optString("explanation", if (hasChanges) "已为你完成智能纠错" else "未发现明显错别字")

        val changesList = mutableListOf<AiCorrectionChange>()
        val changesArray = json.optJSONArray("changes")
        if (changesArray != null) {
            for (i in 0 until changesArray.length()) {
                val obj = changesArray.optJSONObject(i) ?: continue
                changesList.add(
                    AiCorrectionChange(
                        wrong = obj.optString("wrong"),
                        right = obj.optString("right"),
                        reason = obj.optString("reason"),
                    ),
                )
            }
        }

        val suggestionsList = mutableListOf<String>()
        val suggestionsArray = json.optJSONArray("suggestions")
        if (suggestionsArray != null) {
            for (i in 0 until suggestionsArray.length()) {
                val item = suggestionsArray.optString(i)
                if (item.isNotBlank()) suggestionsList.add(item)
            }
        }

        return AiCorrectionResult(
            originalText = text,
            correctedText = correctedText,
            hasChanges = hasChanges,
            explanation = explanation,
            changes = changesList,
            suggestions = suggestionsList,
        )
    }

    override suspend fun predictContinuations(text: String): AiPredictionResult {
        val prompt = if (text.isBlank()) {
            "用户刚开始聊天，请给出 4~5 条自然常用的开场白短语，以及 2 条礼貌问候完整句。"
        } else {
            "用户当前已输入：\n$text\n请给出自然简洁的后续联想短语和润色改写。"
        }

        val jsonString = runWithFallback(
            primary = primaryPredictionModel,
            fallback = fallbackPredictionModel,
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI 联想返回了空结果，请重试。")
        }

        val json = JSONObject(jsonString)
        val continuations = buildList {
            val arr = json.optJSONArray("continuations")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        }
        val rewrites = buildList {
            val arr = json.optJSONArray("toneRewrites")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
        }
        return AiPredictionResult(
            continuations = continuations,
            toneRewrites = rewrites,
        )
    }
}
