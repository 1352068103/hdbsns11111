package com.example.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "DomesticAiRepository"

data class ChatMessage(
    val id: String,
    val role: String, // "user" or "assistant"
    val content: String,
)

/**
 * OpenAI-compatible client supporting domestic Chinese LLM providers
 * (DeepSeek, SiliconFlow, Qwen/DashScope, Zhipu GLM, Kimi/Moonshot) directly over HTTPS
 * using API keys entered by the user inside the app and stored locally on device.
 */
class DomesticAiRepository(
    private val providerProvider: () -> AiProvider,
    private val apiKeyProvider: (AiProvider) -> String,
    private val modelNameProvider: (AiProvider) -> String = { it.modelName },
) : AiRepository {

    private val correctionSystemPrompt = """
        你是「智键输入法」的实时 AI 纠错引擎。用户通常在手机上快速打字，容易出现：
        1. 中文同音错别字（如“在/再”、“的/得/地”、“大字/打字”、“乐/了”）；
        2. 拼音或英文邻键手滑、字母颠倒、漏字、多打重复字；
        3. 口语语病或缺失标点。
        请只返回严格 JSON 对象（不要输出 Markdown 或额外文字），格式如下：
        {
          "correctedText": "纠正后的完整句子，保持原意自然",
          "hasChanges": true,
          "explanation": "简短友好的中文说明",
          "changes": [{"wrong": "原错片段", "right": "正确片段", "reason": "同音字/手滑/漏字/语病"}],
          "suggestions": ["顺手接一句1", "顺手接一句2"]
        }
    """.trimIndent()

    private val predictionSystemPrompt = """
        你是「智键输入法」的智能联想与润色引擎。
        请根据用户已输入的内容，预测 4~5 条自然简短、可以直接接在后面的续写短语（不要重复前半句），并提供 2 条更顺滑或礼貌的整句改写。
        请只返回严格 JSON 对象（不要输出 Markdown 或额外文字），格式如下：
        {
          "continuations": ["续写1", "续写2", "续写3", "续写4"],
          "toneRewrites": ["润色整句1", "润色整句2"]
        }
    """.trimIndent()

    override suspend fun correctText(text: String): AiCorrectionResult {
        val provider = providerProvider()
        val content = callChatCompletions(
            provider = provider,
            systemPrompt = correctionSystemPrompt,
            userPrompt = "请检查并纠正这段输入内容：\n$text",
        )
        val json = parseJsonSafely(content)
        val correctedText = json.optString("correctedText", text)
        val hasChanges = json.optBoolean("hasChanges", correctedText != text)
        val explanation = json.optString(
            "explanation",
            if (hasChanges) "已由 ${provider.displayName} 完成纠错" else "未发现明显错别字",
        )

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

        val suggestionsList = buildList {
            val arr = json.optJSONArray("suggestions")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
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
        val provider = providerProvider()
        val userPrompt = if (text.isBlank()) {
            "用户刚开始聊天，请给出 4~5 条自然常用的开场白短语，以及 2 条礼貌问候完整句。"
        } else {
            "用户当前已输入：\n$text\n请给出自然简洁的后续联想短语和润色改写。"
        }
        val content = callChatCompletions(
            provider = provider,
            systemPrompt = predictionSystemPrompt,
            userPrompt = userPrompt,
        )
        val json = parseJsonSafely(content)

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

    suspend fun fetchAvailableModels(
        provider: AiProvider,
        apiKeyOverride: String = "",
    ): List<String> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride.trim().ifEmpty { apiKeyProvider(provider).trim() }
        if (apiKey.isEmpty()) {
            throw IllegalStateException("请先填写或保存「${provider.displayName}」的 API Key 再拉取模型。")
        }
        if (provider.modelsEndpoint.isBlank()) {
            throw IllegalStateException("「${provider.displayName}」暂不支持拉取模型列表。")
        }

        val conn = (URL(provider.modelsEndpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Accept", "application/json")
        }

        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }.orEmpty()

            if (code !in 200..299) {
                Log.e(TAG, "${provider.displayName} models HTTP $code: $body")
                val errMsg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().takeUnless { it.isNullOrBlank() } ?: "HTTP $code"
                throw IllegalStateException("拉取失败：$errMsg")
            }

            val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val models = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                if (id.isNotEmpty()) models.add(id)
            }
            if (models.isEmpty()) {
                throw IllegalStateException("接口没有返回可用模型。")
            }
            models.sortedWith(String.CASE_INSENSITIVE_ORDER)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun chat(
        history: List<ChatMessage>,
        systemPrompt: String = "你是一位贴心的中文写作与日常助手，擅长小说构思、剧情推进、对白润色和错别字修正。请直接、自然、清晰地回复。",
    ): String = withContext(Dispatchers.IO) {
        val provider = providerProvider()
        val apiKey = apiKeyProvider(provider).trim()
        if (apiKey.isEmpty()) {
            throw IllegalStateException(
                "尚未填写「${provider.displayName}」的 API Key：请前往「设置 → AI 模型引擎」输入并保存后再试。",
            )
        }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(20).forEach { msg ->
                put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
        }

        val payload = JSONObject().apply {
            put("model", modelNameProvider(provider))
            put("temperature", 0.7)
            put("messages", messages)
        }

        val conn = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }.orEmpty()

            if (code !in 200..299) {
                Log.e(TAG, "${provider.displayName} chat HTTP $code: $body")
                val errMsg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().takeUnless { it.isNullOrBlank() } ?: "HTTP $code"
                throw IllegalStateException("${provider.displayName} 回复失败：$errMsg")
            }

            val rawContent = JSONObject(body)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            val content = stripThinkTags(rawContent).ifBlank { rawContent.trim() }

            if (content.isBlank()) {
                throw IllegalStateException("${provider.displayName} 返回了空回复，请重试。")
            }
            content
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun callChatCompletions(
        provider: AiProvider,
        systemPrompt: String,
        userPrompt: String,
    ): String = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider(provider).trim()
        if (apiKey.isEmpty()) {
            throw IllegalStateException(
                "尚未填写「${provider.displayName}」的 API Key：请前往「设置 → AI 模型引擎」输入并保存后再试。",
            )
        }
        val activeModel = modelNameProvider(provider)
        val allowJsonMode = provider.supportsJsonMode && !isReasoningModel(activeModel)

        try {
            executeChatCompletions(
                provider = provider,
                apiKey = apiKey,
                modelId = activeModel,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                useJsonMode = allowJsonMode,
            )
        } catch (e: HttpStatusException) {
            if (allowJsonMode && e.statusCode == 400) {
                Log.w(TAG, "${provider.displayName} rejected response_format for $activeModel, retrying without json_object", e)
                executeChatCompletions(
                    provider = provider,
                    apiKey = apiKey,
                    modelId = activeModel,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    useJsonMode = false,
                )
            } else {
                throw IllegalStateException("${provider.displayName} 调用失败：${e.serverMessage}")
            }
        }
    }

    private fun executeChatCompletions(
        provider: AiProvider,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        useJsonMode: Boolean,
    ): String {
        val payload = JSONObject().apply {
            put("model", modelId)
            put("temperature", 0.2)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    put(JSONObject().put("role", "user").put("content", userPrompt))
                },
            )
            if (useJsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val conn = (URL(provider.endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }.orEmpty()

            if (code !in 200..299) {
                Log.e(TAG, "${provider.displayName} HTTP $code: $body")
                val errMsg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().takeUnless { it.isNullOrBlank() } ?: "HTTP $code"
                throw HttpStatusException(code, errMsg)
            }

            val root = JSONObject(body)
            val content = root
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .trim()

            if (content.isBlank()) {
                throw IllegalStateException("${provider.displayName} 返回了空内容，请重试。")
            }
            return content
        } finally {
            conn.disconnect()
        }
    }

    private fun parseJsonSafely(raw: String): JSONObject =
        runCatching { parseJsonObject(raw) }
            .getOrElse { err ->
                Log.w(TAG, "Invalid JSON from LLM: $raw", err)
                throw IllegalStateException("当前模型返回格式不是有效 JSON，请重试或切换支持结构化输出的模型。")
            }

    private class HttpStatusException(
        val statusCode: Int,
        val serverMessage: String,
    ) : Exception(serverMessage)

    companion object {
        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
        private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
        private val CODE_FENCE_REGEX = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)

        internal fun isReasoningModel(modelId: String): Boolean {
            val lower = modelId.lowercase()
            return "reasoner" in lower || "-r1" in lower || "/r1" in lower || "qwq" in lower || "thinking" in lower
        }

        internal fun stripThinkTags(raw: String): String =
            raw.replace(THINK_BLOCK_REGEX, "")
                .replace(UNCLOSED_THINK_REGEX, "")
                .trim()

        internal fun extractJsonCandidate(raw: String): String {
            val noThink = stripThinkTags(raw)
            val fenced = CODE_FENCE_REGEX.find(noThink)?.groupValues?.getOrNull(1)?.trim()
            val target = fenced ?: noThink
            val start = target.indexOf('{')
            val end = target.lastIndexOf('}')
            return if (start >= 0 && end > start) target.substring(start, end + 1) else target
        }

        internal fun parseJsonObject(raw: String): JSONObject =
            JSONObject(extractJsonCandidate(raw))
    }
}
