package com.example.data.ai

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.data.local.PlannedStep
import com.example.data.model.ChatMessage
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiGenerationResult(
    val content: String,
    val providerName: String,
    val modelUsed: String,
    val fallbackNote: String = ""
)

class ProviderFailureException(
    val statusCode: Int?,
    override val message: String
) : Exception(message)

class MultiAiRouter(
    private val modelManager: ModelManager? = null
) {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(3, 90, TimeUnit.SECONDS))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val firebaseModelCache = mutableMapOf<String, com.google.firebase.ai.GenerativeModel>()

    private fun getFirebaseModel(
        modelName: String,
        isLowDataMode: Boolean
    ): com.google.firebase.ai.GenerativeModel {
        val resolvedModel = modelName.ifBlank { "gemini-3.8-flash" }
        val cacheKey = if (isLowDataMode) "${resolvedModel}_lite" else resolvedModel
        return firebaseModelCache.getOrPut(cacheKey) {
            Firebase.ai.generativeModel(
                modelName = resolvedModel,
                generationConfig = if (isLowDataMode) {
                    generationConfig { maxOutputTokens = 800 }
                } else {
                    null
                },
                systemInstruction = content {
                    text(
                        if (isLowDataMode) {
                            "You are KitMit Cloud AI executing the user's Final Prompt in Low-Data Mode. " +
                                "Give a concise, high-precision answer with clean Markdown and minimal filler."
                        } else {
                            "You are KitMit Cloud AI executing the user's Final Prompt. " +
                                "Deliver a thorough, high-precision, production-quality response using clean Markdown and fenced code blocks with language tags."
                        }
                    )
                }
            )
        }
    }

    suspend fun generateReply(
        prompt: String,
        history: List<ChatMessage>,
        providers: List<ProviderConfig>,
        manualProviderId: String?,
        isFinalPromptMode: Boolean,
        isLowDataMode: Boolean = false,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): Result<AiGenerationResult> {
        val candidates = if (modelManager != null) {
            val ranked = modelManager.resolveOrderedCandidates(
                providers = providers,
                manualProviderId = manualProviderId,
                isFinalPromptMode = isFinalPromptMode
            )
            if (ranked.isEmpty()) {
                return Result.failure(
                    IllegalStateException(
                        if (manualProviderId != null) {
                            "Selected AI provider was not found."
                        } else {
                            "No Idea APIs (Gemini 1, ChatGPT, Groq) configured yet. " +
                                "Add your separate API keys in API Settings, or switch to 'Final Prompt ⚡ Cloud AI' below!"
                        }
                    )
                )
            }
            ranked
        } else {
            when {
                isFinalPromptMode -> {
                    val cloudProviders = providers
                        .filter { it.resolvedType == ProviderType.FIREBASE_AI && it.active }
                        .sortedBy { it.priority }
                    if (cloudProviders.isNotEmpty()) {
                        cloudProviders
                    } else {
                        // Always allow built-in Cloud AI when user explicitly triggers Final Prompt
                        listOf(
                            ProviderConfig(
                                id = "builtin_cloud_ai",
                                name = "KitMit Cloud AI",
                                providerType = ProviderType.FIREBASE_AI.name,
                                modelName = "gemini-3.8-flash",
                                priority = 1L,
                                active = true
                            )
                        )
                    }
                }

                manualProviderId != null -> {
                    val manual = providers.firstOrNull { it.id == manualProviderId }
                        ?: return Result.failure(IllegalStateException("Selected AI provider was not found."))
                    listOf(manual)
                }

                else -> {
                    // In Idea / Step-by-Step mode, auto-switch across user's configured account APIs (Gemini 1, Gemini 2, ChatGPT, Groq...)
                    // keeping built-in Cloud AI idle until the user triggers Final Prompt!
                    val ideaApis = providers
                        .filter { it.active && it.resolvedType != ProviderType.FIREBASE_AI }
                        .sortedWith(compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() })

                    if (ideaApis.isEmpty()) {
                        return Result.failure(
                            IllegalStateException(
                                "No Idea APIs (Gemini 1, ChatGPT, Groq) configured yet. " +
                                    "Add your separate API keys in API Settings, or switch to 'Final Prompt ⚡ Cloud AI' below!"
                            )
                        )
                    }
                    ideaApis
                }
            }
        }

        val failedNotes = mutableListOf<String>()

        for (provider in candidates) {
            try {
                val replyText = when (provider.resolvedType) {
                    ProviderType.FIREBASE_AI -> invokeFirebaseAi(provider, prompt, history, isLowDataMode, imageBytes)
                    ProviderType.OPENAI_COMPATIBLE -> invokeOpenAiCompatible(provider, prompt, history, isLowDataMode, imageBytes, imageMimeType)
                    ProviderType.GEMINI_REST -> invokeGeminiRest(provider, prompt, history, isLowDataMode, imageBytes, imageMimeType)
                }

                modelManager?.recordSuccess(provider.id)

                val fallbackNote = when {
                    isFinalPromptMode -> "Executed with Cloud AI (Final Prompt mode)"
                    failedNotes.isNotEmpty() -> "Auto-switched after: ${failedNotes.joinToString("; ")}"
                    else -> ""
                }

                return Result.success(
                    AiGenerationResult(
                        content = replyText,
                        providerName = provider.name,
                        modelUsed = provider.modelName,
                        fallbackNote = fallbackNote.take(280)
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "Provider ${provider.name} timed out", e)
                modelManager?.recordFailure(provider.id, null, e, "timeout")
                failedNotes.add("${provider.name} (timeout)")
            } catch (e: ProviderFailureException) {
                Log.w(TAG, "Provider ${provider.name} failed (${e.statusCode}): ${e.message}")
                modelManager?.recordFailure(provider.id, e.statusCode, e, e.message)
                val tag = if (e.statusCode == 429) "429 rate-limit" else "HTTP ${e.statusCode ?: "error"}"
                failedNotes.add("${provider.name} ($tag)")
            } catch (e: Exception) {
                Log.e(TAG, "Provider ${provider.name} error", e)
                val shortReason = e.localizedMessage?.take(50) ?: "failed"
                modelManager?.recordFailure(provider.id, null, e, shortReason)
                failedNotes.add("${provider.name} ($shortReason)")
            }
        }

        val summary = failedNotes.joinToString("\n• ", prefix = "All attempted providers failed:\n• ")
        return Result.failure(IllegalStateException(summary))
    }

    /**
     * Uses the user-selected Controller AI (or highest-priority active provider / Cloud AI fallback)
     * to break a request into clean sequential steps and assign each step to the best worker model.
     */
    suspend fun planGuidedSteps(
        prompt: String,
        history: List<ChatMessage>,
        providers: List<ProviderConfig>,
        controllerProviderId: String?,
        isLowDataMode: Boolean
    ): Pair<String, List<PlannedStep>> {
        val effectiveWorkers = modelManager?.resolveActiveWorkers(providers) ?: providers
            .filter { it.active }
            .sortedWith(compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() })
            .ifEmpty { listOf(defaultCloudAiConfig()) }

        val controller = controllerProviderId?.let { id ->
            providers.firstOrNull { it.id == id }
        } ?: effectiveWorkers.first()

        val workerRoster = effectiveWorkers.joinToString("\n") { p ->
            "- id=\"${p.id}\", name=\"${p.name}\", model=\"${p.modelName}\", type=\"${p.resolvedType.label}\""
        }

        val maxSteps = if (isLowDataMode) 2 else 3
        val plannerPrompt = """
            You are the Controller AI Supervisor. Break the user's goal into 2 to $maxSteps clean, sequential steps so work stays organized and never chaotic.
            Assign the single best worker AI from the roster below to each step.
            Available worker AI models:
            $workerRoster

            User goal:
            $prompt

            Respond ONLY with valid JSON (no markdown fences):
            {"steps":[{"title":"Short step title","instruction":"Exact focused task for this step","providerId":"chosen_id","reason":"Why this model fits"}]}
        """.trimIndent()

        val controllerReply = try {
            val reply = when (controller.resolvedType) {
                ProviderType.FIREBASE_AI -> invokeFirebaseAi(controller, plannerPrompt, history.takeLast(2), isLowDataMode)
                ProviderType.OPENAI_COMPATIBLE -> invokeOpenAiCompatible(controller, plannerPrompt, history.takeLast(2), isLowDataMode)
                ProviderType.GEMINI_REST -> invokeGeminiRest(controller, plannerPrompt, history.takeLast(2), isLowDataMode)
            }
            modelManager?.recordSuccess(controller.id)
            reply
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderFailureException) {
            modelManager?.recordFailure(controller.id, e.statusCode, e, e.message)
            null
        } catch (e: Exception) {
            modelManager?.recordFailure(controller.id, null, e, e.localizedMessage ?: "planner failed")
            null
        }

        val parsed = controllerReply?.let { parsePlannedStepsJson(it, effectiveWorkers, maxSteps) }
        val finalSteps = if (!parsed.isNullOrEmpty()) {
            parsed
        } else {
            buildDeterministicFallbackPlan(prompt, effectiveWorkers, maxSteps)
        }
        return controller.name to finalSteps
    }

    /**
     * Executes one step of a Controller-planned workflow using the assigned worker model,
     * falling back cleanly to other active models if the assigned model hits 429 or timeout.
     */
    suspend fun executeGuidedStep(
        step: PlannedStep,
        totalSteps: Int,
        priorStepsSummary: String,
        originalPrompt: String,
        providers: List<ProviderConfig>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): Result<AiGenerationResult> {
        val activeWorkers = modelManager?.resolveActiveWorkers(providers) ?: providers
            .filter { it.active }
            .sortedWith(compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() })
            .ifEmpty { listOf(defaultCloudAiConfig()) }

        val preferred = activeWorkers.firstOrNull { it.id == step.providerId }
        val candidates = buildList {
            if (preferred != null) add(preferred)
            activeWorkers.forEach { if (it.id != preferred?.id) add(it) }
        }

        val stepPrompt = buildString {
            appendLine("Executing Step ${step.index + 1} of $totalSteps: ${step.title}")
            appendLine("Overall User Goal: $originalPrompt")
            if (priorStepsSummary.isNotBlank()) {
                appendLine()
                appendLine("Completed Previous Steps:")
                appendLine(priorStepsSummary)
            }
            appendLine()
            appendLine("Focused Instruction for THIS step:")
            appendLine(step.instruction)
            appendLine()
            append("Stay strictly on this step so the workflow stays organized and builds cleanly on prior steps.")
        }

        val failedNotes = mutableListOf<String>()
        for (worker in candidates) {
            try {
                val replyText = when (worker.resolvedType) {
                    ProviderType.FIREBASE_AI -> invokeFirebaseAi(worker, stepPrompt, emptyList(), isLowDataMode, imageBytes)
                    ProviderType.OPENAI_COMPATIBLE -> invokeOpenAiCompatible(worker, stepPrompt, emptyList(), isLowDataMode, imageBytes, imageMimeType)
                    ProviderType.GEMINI_REST -> invokeGeminiRest(worker, stepPrompt, emptyList(), isLowDataMode, imageBytes, imageMimeType)
                }
                modelManager?.recordSuccess(worker.id)
                val note = if (failedNotes.isNotEmpty()) {
                    "Step ${step.index + 1}/$totalSteps • Auto-switched to ${worker.name} after: ${failedNotes.joinToString("; ")}"
                } else {
                    "Step ${step.index + 1}/$totalSteps • Assigned by Controller (${step.reason.ifBlank { "Best fit" }})"
                }
                return Result.success(
                    AiGenerationResult(
                        content = replyText,
                        providerName = worker.name,
                        modelUsed = worker.modelName,
                        fallbackNote = note.take(280)
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                modelManager?.recordFailure(worker.id, null, e, "timeout")
                failedNotes.add("${worker.name} (timeout)")
            } catch (e: ProviderFailureException) {
                modelManager?.recordFailure(worker.id, e.statusCode, e, e.message)
                val tag = if (e.statusCode == 429) "429 rate-limit" else "HTTP ${e.statusCode ?: "error"}"
                failedNotes.add("${worker.name} ($tag)")
            } catch (e: Exception) {
                val shortReason = e.localizedMessage?.take(40) ?: "failed"
                modelManager?.recordFailure(worker.id, null, e, shortReason)
                failedNotes.add("${worker.name} ($shortReason)")
            }
        }
        return Result.failure(
            IllegalStateException("Step ${step.index + 1} paused: ${failedNotes.joinToString(", ")}")
        )
    }

    private fun defaultCloudAiConfig(): ProviderConfig = ProviderConfig(
        id = "builtin_cloud_ai",
        name = "KitMit Cloud AI",
        providerType = ProviderType.FIREBASE_AI.name,
        modelName = "gemini-3.8-flash",
        priority = 1L,
        active = true
    )

    internal fun parsePlannedStepsJson(
        rawText: String,
        workers: List<ProviderConfig>,
        maxSteps: Int
    ): List<PlannedStep> {
        return runCatching {
            val start = rawText.indexOf('{')
            val end = rawText.lastIndexOf('}')
            if (start < 0 || end <= start) return emptyList()
            val obj = JSONObject(rawText.substring(start, end + 1))
            val arr = obj.optJSONArray("steps") ?: return emptyList()
            val result = mutableListOf<PlannedStep>()
            val limit = minOf(arr.length(), maxSteps)
            for (i in 0 until limit) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("title", "Step ${i + 1}").trim().take(80)
                val instruction = item.optString("instruction", "").trim()
                if (instruction.isBlank()) continue
                val requestedId = item.optString("providerId", "").trim()
                val chosen = workers.firstOrNull { it.id == requestedId }
                    ?: workers[i % workers.size]
                val reason = item.optString("reason", "Selected by Controller AI").trim().take(120)
                result.add(
                    PlannedStep(
                        index = result.size,
                        title = title,
                        instruction = instruction,
                        providerId = chosen.id,
                        providerName = chosen.name,
                        reason = reason
                    )
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    internal fun buildDeterministicFallbackPlan(
        prompt: String,
        workers: List<ProviderConfig>,
        maxSteps: Int
    ): List<PlannedStep> {
        val list = workers.ifEmpty { listOf(defaultCloudAiConfig()) }
        val step1Worker = list[0]
        val step2Worker = list.getOrElse(1) { step1Worker }
        val step3Worker = list.lastOrNull() ?: step1Worker

        val plan = mutableListOf(
            PlannedStep(
                index = 0,
                title = "Plan & Structure",
                instruction = "Analyze the goal and outline a clear, step-by-step plan/architecture without jumping ahead:\n$prompt",
                providerId = step1Worker.id,
                providerName = step1Worker.name,
                reason = "Primary planner model"
            ),
            PlannedStep(
                index = 1,
                title = "Build & Implement",
                instruction = "Using the approved structure above, deliver the complete, clean solution/code for:\n$prompt",
                providerId = step2Worker.id,
                providerName = step2Worker.name,
                reason = "Execution & coding model"
            )
        )
        if (maxSteps >= 3 && list.size >= 3) {
            plan.add(
                PlannedStep(
                    index = 2,
                    title = "Verify & Polish",
                    instruction = "Review the previous implementation for edge cases, bugs, and provide the polished final summary.",
                    providerId = step3Worker.id,
                    providerName = step3Worker.name,
                    reason = "Quality check model"
                )
            )
        }
        return plan
    }

    private fun compactHistory(history: List<ChatMessage>, isLowDataMode: Boolean): List<ChatMessage> {
        val count = if (isLowDataMode) 4 else 12
        val maxChars = if (isLowDataMode) 900 else 8000
        return history.takeLast(count).map { msg ->
            if (msg.content.length > maxChars) {
                msg.copy(content = msg.content.take(maxChars))
            } else {
                msg
            }
        }
    }

    private suspend fun invokeFirebaseAi(
        provider: ProviderConfig,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null
    ): String {
        val model = getFirebaseModel(provider.modelName, isLowDataMode)
        val recentHistory = compactHistory(history, isLowDataMode).map { msg ->
            val role = if (msg.role == "assistant") "model" else "user"
            content(role) { text(msg.content) }
        }
        val timeoutMs = if (isLowDataMode) 35_000L else 55_000L
        val bitmap = if (imageBytes != null && imageBytes.isNotEmpty()) {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        } else {
            null
        }
        val response = try {
            withTimeout(timeoutMs) {
                val chat = model.startChat(history = recentHistory)
                if (bitmap != null) {
                    chat.sendMessage(
                        content("user") {
                            image(bitmap)
                            text(prompt)
                        }
                    )
                } else {
                    chat.sendMessage(prompt)
                }
            }
        } finally {
            bitmap?.recycle()
        }
        val text = response.text?.trim().orEmpty()
        if (text.isBlank()) {
            throw ProviderFailureException(null, "Empty response from ${provider.modelName}")
        }
        return text
    }

    private suspend fun invokeOpenAiCompatible(
        provider: ProviderConfig,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): String = withContext(Dispatchers.IO) {
        val base = provider.baseUrl.trim().trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val messagesJson = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        if (isLowDataMode) {
                            "You are a fast, concise AI partner. Keep replies brief and direct to save mobile data, using clean Markdown."
                        } else {
                            "You are a collaborative AI partner helping the user brainstorm, refine ideas step by step, and craft clear final prompts. Format with clean Markdown."
                        }
                    )
                }
            )
            compactHistory(history, isLowDataMode).forEach { msg ->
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

        val payload = JSONObject().apply {
            put("model", provider.modelName)
            put("messages", messagesJson)
            put("temperature", 0.7)
            if (isLowDataMode) {
                put("max_tokens", 700)
            }
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("HTTP-Referer", "https://kitmit.ai")
            .header("X-Title", "KitMit AI")

        if (provider.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${provider.apiKey.trim()}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = parseErrorMessage(rawBody).ifBlank { response.message }
                throw ProviderFailureException(response.code, errMsg)
            }
            val json = JSONObject(rawBody)
            val choices = json.optJSONArray("choices")
            val firstChoice = choices?.optJSONObject(0)
            val contentText = firstChoice?.optJSONObject("message")?.optString("content")?.trim().orEmpty()
            if (contentText.isBlank()) {
                throw ProviderFailureException(response.code, "Empty completion returned")
            }
            contentText
        }
    }

    private suspend fun invokeGeminiRest(
        provider: ProviderConfig,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): String = withContext(Dispatchers.IO) {
        val base = provider.baseUrl.trim().trimEnd('/').ifBlank {
            "https://generativelanguage.googleapis.com/v1beta"
        }
        val key = provider.apiKey.trim()
        if (key.isBlank()) {
            throw ProviderFailureException(401, "API key is missing for ${provider.name}")
        }
        val endpoint = "$base/models/${provider.modelName}:generateContent?key=$key"

        val contentsArray = JSONArray().apply {
            compactHistory(history, isLowDataMode).forEach { msg ->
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

        val payload = JSONObject().apply {
            put("contents", contentsArray)
            if (isLowDataMode) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "Be concise and direct to save mobile data while keeping Markdown clean."
                            )
                        )
                    )
                )
                put("generationConfig", JSONObject().put("maxOutputTokens", 800))
            }
        }

        val request = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = parseErrorMessage(rawBody).ifBlank { response.message }
                throw ProviderFailureException(response.code, errMsg)
            }
            val json = JSONObject(rawBody)
            val candidates = json.optJSONArray("candidates")
            val parts = candidates?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val text = parts?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
            if (text.isBlank()) {
                throw ProviderFailureException(response.code, "Empty Gemini REST response")
            }
            text
        }
    }

    private fun parseErrorMessage(rawBody: String): String {
        return try {
            val json = JSONObject(rawBody)
            json.optJSONObject("error")?.optString("message")
                ?: json.optString("detail")
                ?: json.optString("message")
                ?: ""
        } catch (_: Exception) {
            rawBody.take(120)
        }
    }

    companion object {
        private const val TAG = "MultiAiRouter"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
