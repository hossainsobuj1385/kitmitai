package com.example.data.ai

import android.util.Base64
import com.example.data.model.ChatMessage
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class DetectedApiProtocol(val displayLabel: String) {
    OPENAI_COMPATIBLE("OpenAI Chat Completions"),
    GEMINI_OPENAI("Gemini OpenAI-Compatible"),
    GEMINI_NATIVE("Gemini Native REST"),
    ANTHROPIC_NATIVE("Anthropic Messages API"),
    FIREBASE_AI("KitMit Cloud AI")
}

data class ConnectionTestResult(
    val success: Boolean,
    val statusCode: Int? = null,
    val protocol: DetectedApiProtocol,
    val selectedModel: String = "",
    val discoveredModels: List<String> = emptyList(),
    val message: String,
    val latencyMs: Long = 0L
)

/**
 * Handles URL normalization, protocol auto-detection, model discovery,
 * native/OpenAI-compatible request adaptation, streaming/JSON parsing, and connection verification.
 */
object ApiCompatibilityEngine {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val KNOWN_ENDPOINT_SUFFIXES = listOf(
        "/chat/completions",
        "/completions",
        "/responses",
        "/messages",
        "/models"
    )
    private val NON_CHAT_MODEL_KEYWORDS = listOf(
        "embedding",
        "embed-",
        "text-embedding",
        "whisper",
        "tts-",
        "dall-e",
        "moderation",
        "imagen",
        "veo-",
        "aqa",
        "rerank",
        "audio-",
        "realtime"
    )

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.trimEnd('/')
    }

    fun isValidHttpUrl(rawUrl: String): Boolean {
        val normalized = normalizeBaseUrl(rawUrl)
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) return false
        return runCatching {
            val uri = URI(normalized)
            !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun detectProtocol(provider: ProviderConfig): DetectedApiProtocol {
        if (provider.resolvedType == ProviderType.FIREBASE_AI) {
            return DetectedApiProtocol.FIREBASE_AI
        }
        val lowerUrl = normalizeBaseUrl(provider.baseUrl).lowercase()
        val lowerName = provider.name.trim().lowercase()
        return when {
            lowerUrl.contains("generativelanguage.googleapis.com") && lowerUrl.contains("/openai") ->
                DetectedApiProtocol.GEMINI_OPENAI

            lowerUrl.contains("generativelanguage.googleapis.com") ||
                lowerUrl.contains(":generatecontent") ||
                (provider.resolvedType == ProviderType.GEMINI_REST && !lowerUrl.contains("/openai")) ->
                DetectedApiProtocol.GEMINI_NATIVE

            lowerUrl.contains("api.anthropic.com") ||
                lowerUrl.endsWith("/v1/messages") ||
                lowerUrl.endsWith("/messages") ||
                lowerName.contains("anthropic") ||
                lowerName.contains("claude") ->
                DetectedApiProtocol.ANTHROPIC_NATIVE

            else -> DetectedApiProtocol.OPENAI_COMPATIBLE
        }
    }

    fun stripKnownEndpointSuffix(normalizedUrl: String): String {
        var base = normalizeBaseUrl(normalizedUrl)
        // Strip Gemini native :generateContent if user pasted full action URL
        val generateIdx = base.indexOf("/models/", ignoreCase = true)
        if (generateIdx >= 0 && base.contains(":generateContent", ignoreCase = true)) {
            base = base.substring(0, generateIdx)
        }
        var changed = true
        while (changed) {
            changed = false
            for (suffix in KNOWN_ENDPOINT_SUFFIXES) {
                if (base.endsWith(suffix, ignoreCase = true)) {
                    base = base.dropLast(suffix.length).trimEnd('/')
                    changed = true
                    break
                }
            }
        }
        return base
    }

    fun buildChatEndpoint(
        rawBaseUrl: String,
        protocol: DetectedApiProtocol,
        modelName: String = ""
    ): String {
        val normalized = normalizeBaseUrl(rawBaseUrl)
        if (normalized.isEmpty()) return ""
        return when (protocol) {
            DetectedApiProtocol.OPENAI_COMPATIBLE,
            DetectedApiProtocol.GEMINI_OPENAI -> {
                if (normalized.endsWith("/chat/completions", ignoreCase = true)) {
                    normalized
                } else {
                    val base = stripKnownEndpointSuffix(normalized)
                    "$base/chat/completions"
                }
            }

            DetectedApiProtocol.GEMINI_NATIVE -> {
                val resolvedModel = modelName.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }
                if (normalized.contains(":generateContent", ignoreCase = true)) {
                    normalized
                } else {
                    val base = stripKnownEndpointSuffix(normalized)
                        .ifBlank { "https://generativelanguage.googleapis.com/v1beta" }
                    "$base/models/$resolvedModel:generateContent"
                }
            }

            DetectedApiProtocol.ANTHROPIC_NATIVE -> {
                if (normalized.endsWith("/messages", ignoreCase = true)) {
                    normalized
                } else {
                    val base = stripKnownEndpointSuffix(normalized)
                        .ifBlank { "https://api.anthropic.com/v1" }
                    "$base/messages"
                }
            }

            DetectedApiProtocol.FIREBASE_AI -> ""
        }
    }

    fun buildModelsEndpointCandidates(
        rawBaseUrl: String,
        protocol: DetectedApiProtocol
    ): List<String> {
        val base = stripKnownEndpointSuffix(rawBaseUrl)
        if (base.isEmpty()) return emptyList()
        return when (protocol) {
            DetectedApiProtocol.FIREBASE_AI -> emptyList()
            DetectedApiProtocol.GEMINI_OPENAI -> listOf("$base/models")
            DetectedApiProtocol.GEMINI_NATIVE -> listOf("$base/models")
            DetectedApiProtocol.ANTHROPIC_NATIVE -> listOf("$base/models")
            DetectedApiProtocol.OPENAI_COMPATIBLE -> {
                val uriPath = runCatching { URI(base).path.orEmpty().trimEnd('/') }.getOrDefault("")
                if (uriPath.isEmpty()) {
                    listOf("$base/v1/models", "$base/models")
                } else {
                    listOf("$base/models")
                }
            }
        }.distinct()
    }

    fun inferFallbackModels(provider: ProviderConfig, protocol: DetectedApiProtocol): List<String> {
        val explicit = provider.modelName.trim()
            .takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        val url = normalizeBaseUrl(provider.baseUrl).lowercase()
        val name = provider.name.lowercase()
        val defaults = when {
            protocol == DetectedApiProtocol.GEMINI_OPENAI ||
                protocol == DetectedApiProtocol.GEMINI_NATIVE ||
                url.contains("generativelanguage.googleapis.com") ||
                name.contains("gemini") ->
                listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-2.5-pro")

            protocol == DetectedApiProtocol.ANTHROPIC_NATIVE ||
                url.contains("anthropic.com") ||
                name.contains("claude") ->
                listOf("claude-3-5-haiku-latest", "claude-3-5-sonnet-latest")

            url.contains("api.groq.com") || name.contains("groq") ->
                listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant")

            url.contains("openrouter.ai") || name.contains("openrouter") ->
                listOf("meta-llama/llama-3.3-70b-instruct:free", "google/gemma-3-27b-it:free")

            url.contains("api.mistral.ai") || name.contains("mistral") ->
                listOf("mistral-small-latest", "open-mistral-nemo")

            url.contains("deepseek.com") || name.contains("deepseek") ->
                listOf("deepseek-chat", "deepseek-reasoner")

            url.contains("huggingface.co") || name.contains("hugging") || name.contains("qwen") ->
                listOf("Qwen/Qwen2.5-72B-Instruct", "meta-llama/Llama-3.3-70B-Instruct")

            url.contains("api.openai.com") || name.contains("openai") || name.contains("chatgpt") ->
                listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4o")

            else ->
                listOf("gpt-4o-mini", "gemini-2.5-flash", "llama-3.3-70b-versatile")
        }
        return buildList {
            if (explicit != null) add(explicit)
            defaults.forEach { if (it !in this) add(it) }
        }
    }

    fun inferPrimaryFallbackModel(provider: ProviderConfig): String {
        val protocol = detectProtocol(provider)
        return inferFallbackModels(provider, protocol).first()
    }

    suspend fun discoverModels(
        provider: ProviderConfig,
        httpClient: OkHttpClient
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val protocol = detectProtocol(provider)
        if (protocol == DetectedApiProtocol.FIREBASE_AI) {
            return@withContext Result.success(listOf(provider.modelName.ifBlank { "gemini-3.8-flash" }))
        }
        val key = provider.apiKey.trim()
        if (key.isEmpty()) {
            return@withContext Result.failure(ProviderFailureException(401, "API key is required."))
        }
        val endpoints = buildModelsEndpointCandidates(provider.baseUrl, protocol)
        if (endpoints.isEmpty()) {
            return@withContext Result.failure(ProviderFailureException(400, "Valid endpoint URL is required."))
        }

        var lastFailure: Throwable? = null
        for (url in endpoints) {
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")

            when (protocol) {
                DetectedApiProtocol.GEMINI_NATIVE -> {
                    reqBuilder.header("x-goog-api-key", key)
                }

                DetectedApiProtocol.ANTHROPIC_NATIVE -> {
                    reqBuilder.header("x-api-key", key)
                    reqBuilder.header("anthropic-version", "2023-06-01")
                }

                else -> {
                    reqBuilder.header("Authorization", "Bearer $key")
                }
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    val rawBody = response.body?.bytes()?.toString(Charsets.UTF_8).orEmpty()
                    if (!response.isSuccessful) {
                        val errMsg = ProviderCredentialVault.redactSecrets(
                            parseErrorMessage(rawBody).ifBlank { response.message },
                            listOf(key)
                        )
                        val ex = ProviderFailureException(response.code, errMsg)
                        lastFailure = ex
                        // Immediate failure on auth issues instead of probing secondary /models URLs
                        if (response.code == 401 || response.code == 403 || response.code == 429) {
                            return@withContext Result.failure(ex)
                        }
                        continue
                    }

                    val discovered = parseModelsListResponse(rawBody, protocol)
                    if (discovered.isNotEmpty()) {
                        return@withContext Result.success(rankCompatibleModels(discovered, protocol))
                    }
                }
            } catch (e: Exception) {
                lastFailure = e
            }
        }
        Result.failure(lastFailure ?: IllegalStateException("Model discovery returned no models"))
    }

    internal fun parseModelsListResponse(
        rawBody: String,
        protocol: DetectedApiProtocol
    ): List<String> {
        return runCatching {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return emptyList()
            val models = mutableListOf<String>()

            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i)
                    val id = item?.optString("id").orEmpty().ifBlank { item?.optString("name").orEmpty() }
                    if (id.isNotBlank()) models.add(cleanDiscoveredModelId(id, protocol))
                }
                return models.distinct()
            }

            val json = JSONObject(trimmed)
            val dataArray = json.optJSONArray("data")
            if (dataArray != null) {
                for (i in 0 until dataArray.length()) {
                    val item = dataArray.optJSONObject(i) ?: continue
                    val id = item.optString("id").ifBlank { item.optString("name") }
                    if (id.isNotBlank()) models.add(cleanDiscoveredModelId(id, protocol))
                }
            }
            val modelsArray = json.optJSONArray("models")
            if (modelsArray != null) {
                for (i in 0 until modelsArray.length()) {
                    val item = modelsArray.optJSONObject(i) ?: continue
                    val methods = item.optJSONArray("supportedGenerationMethods")
                    if (methods != null && protocol == DetectedApiProtocol.GEMINI_NATIVE) {
                        val supportsGen = (0 until methods.length()).any { idx ->
                            methods.optString(idx) == "generateContent"
                        }
                        if (!supportsGen) continue
                    }
                    val rawId = item.optString("id").ifBlank { item.optString("name") }
                    if (rawId.isNotBlank()) models.add(cleanDiscoveredModelId(rawId, protocol))
                }
            }
            models.filter { it.isNotBlank() }.distinct()
        }.getOrDefault(emptyList())
    }

    private fun cleanDiscoveredModelId(rawId: String, protocol: DetectedApiProtocol): String {
        val cleaned = rawId.trim()
        return when (protocol) {
            DetectedApiProtocol.GEMINI_NATIVE,
            DetectedApiProtocol.GEMINI_OPENAI -> cleaned.removePrefix("models/")
            else -> cleaned
        }
    }

    internal fun rankCompatibleModels(
        models: List<String>,
        protocol: DetectedApiProtocol
    ): List<String> {
        val filtered = models.filter { id ->
            val lower = id.lowercase()
            NON_CHAT_MODEL_KEYWORDS.none { kw -> lower.contains(kw) }
        }.ifEmpty { models }

        val preferredOrder = when (protocol) {
            DetectedApiProtocol.GEMINI_OPENAI,
            DetectedApiProtocol.GEMINI_NATIVE -> listOf(
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-2.5-pro",
                "gemini-1.5-flash",
                "gemini-1.5-pro"
            )

            DetectedApiProtocol.ANTHROPIC_NATIVE -> listOf(
                "claude-3-5-haiku",
                "claude-3-5-sonnet",
                "claude-3-7-sonnet",
                "claude-sonnet-4"
            )

            else -> listOf(
                "gpt-4o-mini",
                "gpt-4.1-mini",
                "gpt-4o",
                "gemini-2.5-flash",
                "llama-3.3-70b",
                "deepseek-chat",
                "mistral-small",
                "qwen2.5-72b",
                ":free"
            )
        }

        return filtered.sortedWith(
            compareBy<String>(
                { id ->
                    val lower = id.lowercase()
                    val idx = preferredOrder.indexOfFirst { pref -> lower.contains(pref) }
                    if (idx >= 0) idx else preferredOrder.size + 1
                },
                { if (it.lowercase().contains("preview") || it.lowercase().contains("exp")) 1 else 0 },
                { it.length }
            )
        )
    }

    suspend fun testConnection(
        provider: ProviderConfig,
        httpClient: OkHttpClient,
        testPrompt: String = "Reply OK"
    ): ConnectionTestResult {
        val started = System.currentTimeMillis()
        val protocol = detectProtocol(provider)

        if (protocol == DetectedApiProtocol.FIREBASE_AI) {
            return ConnectionTestResult(
                success = true,
                statusCode = 200,
                protocol = protocol,
                selectedModel = provider.modelName.ifBlank { "gemini-3.8-flash" },
                message = "Built-in Cloud AI ready via Firebase App Check.",
                latencyMs = System.currentTimeMillis() - started
            )
        }

        if (!isValidHttpUrl(provider.baseUrl)) {
            return ConnectionTestResult(
                success = false,
                protocol = protocol,
                message = "Invalid endpoint URL. Must start with http:// or https:// and contain a valid host.",
                latencyMs = System.currentTimeMillis() - started
            )
        }

        val key = provider.apiKey.trim()
        if (key.isEmpty()) {
            return ConnectionTestResult(
                success = false,
                statusCode = 401,
                protocol = protocol,
                message = "API key is missing. Enter a valid API key to test connection.",
                latencyMs = System.currentTimeMillis() - started
            )
        }

        // Step 1: Attempt model discovery (if supported by endpoint)
        val discovery = discoverModels(provider, httpClient)
        discovery.exceptionOrNull()?.let { err ->
            if (err is ProviderFailureException && err.statusCode in setOf(401, 403, 429)) {
                return ConnectionTestResult(
                    success = false,
                    statusCode = err.statusCode,
                    protocol = protocol,
                    message = classifyFailureMessage(err.statusCode, err.message, listOf(key)),
                    latencyMs = System.currentTimeMillis() - started
                )
            }
        }

        val discoveredList = discovery.getOrDefault(emptyList())
        val explicitModel = provider.modelName.trim()
            .takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        val candidateModels = buildList {
            if (explicitModel != null) add(explicitModel)
            discoveredList.take(3).forEach { if (it !in this) add(it) }
            if (isEmpty()) {
                inferFallbackModels(provider, protocol).forEach { if (it !in this) add(it) }
            }
        }

        // Step 2: Verify an actual completion call so we never falsely report success
        var lastErrorCode: Int? = null
        var lastErrorMsg = "Could not connect to endpoint."
        for (modelId in candidateModels) {
            val checkProvider = provider.copy(modelName = modelId)
            try {
                val reply = invokeAdaptedHttp(
                    provider = checkProvider,
                    protocol = protocol,
                    prompt = testPrompt,
                    history = emptyList(),
                    isLowDataMode = true,
                    httpClient = httpClient,
                    maxTokensOverride = 24
                )
                if (reply.isNotBlank()) {
                    val discoveryNote = if (discoveredList.isNotEmpty()) {
                        "${discoveredList.size} model(s) discovered"
                    } else {
                        "fallback model verified"
                    }
                    return ConnectionTestResult(
                        success = true,
                        statusCode = 200,
                        protocol = protocol,
                        selectedModel = modelId,
                        discoveredModels = discoveredList,
                        message = "Connected (${protocol.displayLabel}) • Active model: $modelId ($discoveryNote)",
                        latencyMs = System.currentTimeMillis() - started
                    )
                }
            } catch (e: ProviderFailureException) {
                lastErrorCode = e.statusCode
                lastErrorMsg = classifyFailureMessage(e.statusCode, e.message, listOf(key))
                // Stop immediately on auth or rate-limit/quota errors
                if (e.statusCode in setOf(401, 403, 429)) {
                    return ConnectionTestResult(
                        success = false,
                        statusCode = e.statusCode,
                        protocol = protocol,
                        discoveredModels = discoveredList,
                        message = lastErrorMsg,
                        latencyMs = System.currentTimeMillis() - started
                    )
                }
            } catch (e: Exception) {
                lastErrorMsg = classifyExceptionMessage(e, listOf(key))
                if (e is UnknownHostException || e is SocketTimeoutException) {
                    break
                }
            }
        }

        return ConnectionTestResult(
            success = false,
            statusCode = lastErrorCode,
            protocol = protocol,
            discoveredModels = discoveredList,
            message = lastErrorMsg,
            latencyMs = System.currentTimeMillis() - started
        )
    }

    suspend fun invokeAdaptedHttp(
        provider: ProviderConfig,
        protocol: DetectedApiProtocol,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        httpClient: OkHttpClient,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        maxTokensOverride: Int? = null
    ): String = withContext(Dispatchers.IO) {
        val key = provider.apiKey.trim()
        if (key.isEmpty()) {
            throw ProviderFailureException(401, "API key is missing for ${provider.name}")
        }
        val endpoint = buildChatEndpoint(provider.baseUrl, protocol, provider.modelName)
        if (!isValidHttpUrl(endpoint)) {
            throw ProviderFailureException(400, "Invalid endpoint URL for ${provider.name}")
        }

        val cleanedHistory = sanitizeHistoryForRequest(history, prompt, isLowDataMode)
        val effectiveMaxTokens = resolveOutputTokenLimit(isLowDataMode, maxTokensOverride)
        val payload = when (protocol) {
            DetectedApiProtocol.OPENAI_COMPATIBLE,
            DetectedApiProtocol.GEMINI_OPENAI ->
                buildOpenAiPayload(
                    provider.modelName,
                    prompt,
                    cleanedHistory,
                    isLowDataMode,
                    imageBytes,
                    imageMimeType,
                    effectiveMaxTokens
                )

            DetectedApiProtocol.GEMINI_NATIVE ->
                buildGeminiNativePayload(
                    prompt,
                    cleanedHistory,
                    imageBytes,
                    imageMimeType,
                    effectiveMaxTokens
                )

            DetectedApiProtocol.ANTHROPIC_NATIVE ->
                buildAnthropicPayload(
                    provider.modelName,
                    prompt,
                    cleanedHistory,
                    imageBytes,
                    imageMimeType,
                    effectiveMaxTokens
                )

            DetectedApiProtocol.FIREBASE_AI ->
                throw IllegalStateException("Firebase AI should use Firebase SDK directly")
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json, text/event-stream")

        when (protocol) {
            DetectedApiProtocol.GEMINI_NATIVE -> {
                reqBuilder.header("x-goog-api-key", key)
            }

            DetectedApiProtocol.ANTHROPIC_NATIVE -> {
                reqBuilder.header("x-api-key", key)
                reqBuilder.header("anthropic-version", "2023-06-01")
            }

            else -> {
                reqBuilder.header("Authorization", "Bearer $key")
                reqBuilder.header("HTTP-Referer", "https://kitmit.ai")
                reqBuilder.header("X-Title", "KitMit AI")
            }
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val contentType = response.header("Content-Type").orEmpty()
            val rawBody = response.body?.bytes()?.toString(Charsets.UTF_8).orEmpty()

            if (!response.isSuccessful) {
                val parsedErr = ProviderCredentialVault.redactSecrets(
                    parseErrorMessage(rawBody).ifBlank { response.message },
                    listOf(key)
                )
                throw ProviderFailureException(response.code, parsedErr)
            }

            val parsedText = parseChatResponse(rawBody, contentType, protocol).trim()
            if (parsedText.isBlank()) {
                val blockHint = extractSafetyOrEmptyHint(rawBody)
                throw ProviderFailureException(
                    response.code,
                    blockHint ?: "Provider returned an empty response."
                )
            }
            parsedText
        }
    }

    internal fun resolveOutputTokenLimit(
        isLowDataMode: Boolean,
        maxTokensOverride: Int? = null
    ): Int {
        if (maxTokensOverride != null && maxTokensOverride > 0) {
            return maxTokensOverride.coerceIn(8, 4096)
        }
        return if (isLowDataMode) 512 else 1536
    }

    internal fun sanitizeHistoryForRequest(
        history: List<ChatMessage>,
        currentPrompt: String,
        isLowDataMode: Boolean
    ): List<ChatMessage> {
        val count = if (isLowDataMode) 4 else 6
        val maxCharsPerMessage = if (isLowDataMode) 500 else 1500
        val totalCharBudget = if (isLowDataMode) 1500 else 4500

        val recent = history
            .filter { it.content.isNotBlank() }
            .takeLast(count)
            .toMutableList()

        // Prevent duplicate user prompt when retrying/resuming checkpoints
        val cleanCurrent = currentPrompt.trim()
        while (recent.isNotEmpty() &&
            recent.last().role == "user" &&
            recent.last().content.trim() == cleanCurrent
        ) {
            recent.removeAt(recent.lastIndex)
        }

        val truncated = recent.map { msg ->
            if (msg.content.length > maxCharsPerMessage) {
                msg.copy(content = msg.content.take(maxCharsPerMessage) + "…")
            } else {
                msg
            }
        }

        // Enforce strict overall token/character budget keeping newest turns first
        val bounded = ArrayDeque<ChatMessage>()
        var remaining = totalCharBudget
        for (msg in truncated.asReversed()) {
            if (remaining <= 0) break
            val content = if (msg.content.length <= remaining) {
                msg.content
            } else if (remaining >= 80) {
                msg.content.take(remaining) + "…"
            } else {
                break
            }
            bounded.addFirst(msg.copy(content = content))
            remaining -= content.length
        }
        return bounded.toList()
    }

    internal fun buildOpenAiPayload(
        modelName: String,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        maxTokensOverride: Int? = null
    ): JSONObject {
        val outputLimit = resolveOutputTokenLimit(isLowDataMode, maxTokensOverride)
        val messagesJson = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        if (isLowDataMode) {
                            "Concise AI assistant. Use clear Markdown."
                        } else {
                            "Helpful AI assistant. Use clear Markdown."
                        }
                    )
                }
            )
            history.forEach { msg ->
                put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "assistant" else "user")
                        put("content", msg.content)
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    if (imageBytes != null && imageBytes.isNotEmpty()) {
                        val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                        put(
                            "content",
                            JSONArray().apply {
                                put(
                                    JSONObject().apply {
                                        put("type", "text")
                                        put("text", prompt)
                                    }
                                )
                                put(
                                    JSONObject().apply {
                                        put("type", "image_url")
                                        put(
                                            "image_url",
                                            JSONObject().put("url", "data:$imageMimeType;base64,$b64")
                                        )
                                    }
                                )
                            }
                        )
                    } else {
                        put("content", prompt)
                    }
                }
            )
        }

        return JSONObject().apply {
            put("model", modelName)
            put("messages", messagesJson)
            put("temperature", 0.7)
            put("stream", false)
            put("max_tokens", outputLimit)
        }
    }

    private fun buildGeminiNativePayload(
        prompt: String,
        history: List<ChatMessage>,
        imageBytes: ByteArray?,
        imageMimeType: String,
        maxOutputTokens: Int
    ): JSONObject {
        val contentsArray = JSONArray().apply {
            history.forEach { msg ->
                put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "model" else "user")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    put(
                        "parts",
                        JSONArray().apply {
                            put(JSONObject().put("text", prompt))
                            if (imageBytes != null && imageBytes.isNotEmpty()) {
                                val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                                put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject().apply {
                                            put("mimeType", imageMimeType)
                                            put("data", b64)
                                        }
                                    )
                                )
                            }
                        }
                    )
                }
            )
        }

        return JSONObject().apply {
            put("contents", contentsArray)
            put("generationConfig", JSONObject().put("maxOutputTokens", maxOutputTokens))
        }
    }

    private fun buildAnthropicPayload(
        modelName: String,
        prompt: String,
        history: List<ChatMessage>,
        imageBytes: ByteArray?,
        imageMimeType: String,
        maxTokens: Int
    ): JSONObject {
        val messagesArray = JSONArray().apply {
            history.forEach { msg ->
                put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "assistant" else "user")
                        put("content", msg.content)
                    }
                )
            }
            put(
                JSONObject().apply {
                    put("role", "user")
                    if (imageBytes != null && imageBytes.isNotEmpty()) {
                        val b64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                        put(
                            "content",
                            JSONArray().apply {
                                put(
                                    JSONObject().apply {
                                        put("type", "image")
                                        put(
                                            "source",
                                            JSONObject().apply {
                                                put("type", "base64")
                                                put("media_type", imageMimeType)
                                                put("data", b64)
                                            }
                                        )
                                    }
                                )
                                put(
                                    JSONObject().apply {
                                        put("type", "text")
                                        put("text", prompt)
                                    }
                                )
                            }
                        )
                    } else {
                        put("content", prompt)
                    }
                }
            )
        }

        return JSONObject().apply {
            put("model", modelName)
            put("max_tokens", maxTokens)
            put("messages", messagesArray)
        }
    }

    internal fun parseChatResponse(
        rawBody: String,
        contentType: String = "",
        protocol: DetectedApiProtocol = DetectedApiProtocol.OPENAI_COMPATIBLE
    ): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return ""

        // Support SSE streams (text/event-stream or data: lines)
        if (contentType.contains("text/event-stream", ignoreCase = true) ||
            trimmed.startsWith("data:")
        ) {
            return parseSseStream(trimmed)
        }

        val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return ""

        // 1. OpenAI Chat Completions / Responses
        val choices = json.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val firstChoice = choices.optJSONObject(0)
            val messageObj = firstChoice?.optJSONObject("message")
            if (messageObj != null) {
                val extracted = extractContentField(messageObj.opt("content"))
                if (extracted.isNotBlank()) return extracted
                val reasoning = messageObj.optString("reasoning_content").trim()
                if (reasoning.isNotBlank()) return reasoning
            }
            val legacyText = firstChoice?.optString("text")?.trim().orEmpty()
            if (legacyText.isNotBlank()) return legacyText
        }

        val outputText = json.optString("output_text").trim()
        if (outputText.isNotBlank()) return outputText

        // 2. Gemini Native REST
        val candidates = json.optJSONArray("candidates")
        if (candidates != null && candidates.length() > 0) {
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                val combined = buildString {
                    for (i in 0 until parts.length()) {
                        val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (partText.isNotEmpty()) append(partText)
                    }
                }.trim()
                if (combined.isNotBlank()) return combined
            }
        }

        // 3. Anthropic Native Messages API (content is array of {type: "text", text: "..."})
        if (protocol == DetectedApiProtocol.ANTHROPIC_NATIVE || json.has("content")) {
            val extracted = extractContentField(json.opt("content"))
            if (extracted.isNotBlank()) return extracted
        }

        // 4. Generic fallback (Ollama / custom proxy)
        return json.optString("response").trim()
            .ifBlank { json.optString("text").trim() }
    }

    private fun parseSseStream(rawStream: String): String {
        val builder = StringBuilder()
        rawStream.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("data:")) return@forEach
            val payload = trimmed.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]") return@forEach
            val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: return@forEach

            // OpenAI delta chunk
            val delta = chunk.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
            if (delta != null) {
                val content = extractContentField(delta.opt("content"), trimResult = false)
                if (content.isNotEmpty()) builder.append(content)
            }

            // Anthropic SSE delta chunk
            val anthropicDelta = chunk.optJSONObject("delta")?.optString("text").orEmpty()
            if (anthropicDelta.isNotEmpty()) builder.append(anthropicDelta)

            // Gemini SSE candidate chunk
            val parts = chunk.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
                    if (partText.isNotEmpty()) builder.append(partText)
                }
            }
        }
        return builder.toString().trim()
    }

    private fun extractContentField(rawContent: Any?, trimResult: Boolean = true): String {
        val raw = when (rawContent) {
            is String -> rawContent
            is JSONArray -> buildString {
                for (i in 0 until rawContent.length()) {
                    val item = rawContent.opt(i)
                    when (item) {
                        is String -> append(item)
                        is JSONObject -> {
                            val type = item.optString("type")
                            if (type.isBlank() || type == "text" || type == "output_text") {
                                val textVal = item.optString("text")
                                    .ifBlank { item.optJSONObject("text")?.optString("value").orEmpty() }
                                if (textVal.isNotEmpty()) append(textVal)
                            }
                        }
                    }
                }
            }

            is JSONObject -> rawContent.optString("text")
            else -> ""
        }
        return if (trimResult) raw.trim() else raw
    }

    private fun extractSafetyOrEmptyHint(rawBody: String): String? {
        return runCatching {
            val json = JSONObject(rawBody)
            val blockReason = json.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank()) {
                return "Response blocked by provider safety filter ($blockReason)."
            }
            val finishReason = json.optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason").orEmpty()
            if (finishReason == "SAFETY" || finishReason == "RECITATION") {
                return "Response stopped by provider policy ($finishReason)."
            }
            null
        }.getOrNull()
    }

    internal fun parseErrorMessage(rawBody: String): String {
        return runCatching {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return ""
            val json = JSONObject(trimmed)
            json.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: json.optString("detail").takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
                ?: ""
        }.getOrElse {
            rawBody.take(160)
        }
    }

    fun classifyFailureMessage(
        statusCode: Int?,
        rawMessage: String,
        knownSecrets: Collection<String> = emptyList()
    ): String {
        val safeMsg = ProviderCredentialVault.redactSecrets(rawMessage, knownSecrets).trim()
        val lower = safeMsg.lowercase()
        val prefix = when (statusCode) {
            401 -> "Authentication failed (HTTP 401): Invalid or unauthorized API key."
            403 -> "Access denied (HTTP 403): API key lacks permission or billing is restricted."
            404 -> when {
                lower.contains("model") -> "Model not found (HTTP 404): Selected model ID is unsupported."
                else -> "Endpoint not found (HTTP 404): Check your Base URL / API endpoint path."
            }

            429 -> if (lower.contains("quota") || lower.contains("exceeded") || lower.contains("insufficient")) {
                "Quota exceeded (HTTP 429): Free/account quota limit reached."
            } else {
                "Rate limited (HTTP 429): Too many requests right now."
            }

            402 -> "Quota / billing issue (HTTP 402): Provider account needs credit or quota."
            500, 502, 503, 504 -> "Provider server error (HTTP $statusCode): Service temporarily unavailable."
            400, 422 -> if (lower.contains("model")) {
                "Invalid model ID (HTTP $statusCode): $safeMsg"
            } else {
                "Unsupported request format (HTTP $statusCode): $safeMsg"
            }

            else -> safeMsg.ifBlank { "Request failed" }
        }
        return if (safeMsg.isNotBlank() && statusCode in setOf(401, 403, 404, 429, 500, 502, 503, 504)) {
            "$prefix (${safeMsg.take(120)})"
        } else {
            prefix.take(220)
        }
    }

    fun classifyExceptionMessage(
        error: Throwable,
        knownSecrets: Collection<String> = emptyList()
    ): String {
        val safe = ProviderCredentialVault.redactSecrets(error.localizedMessage ?: "", knownSecrets)
        return when {
            error is SocketTimeoutException -> "Request timed out. Check your internet speed or endpoint."
            error is UnknownHostException -> "Could not reach host. Verify the Endpoint URL and internet connection."
            safe.isNotBlank() -> safe.take(180)
            else -> "Connection failed."
        }
    }
}
