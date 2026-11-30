package com.example.data.ai

import android.graphics.BitmapFactory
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
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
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
    private val modelManager: ModelManager? = null,
    customHttpClient: OkHttpClient? = null
) {

    private val httpClient: OkHttpClient by lazy {
        customHttpClient ?: OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 90, TimeUnit.SECONDS))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val discoveredModelsCache = ConcurrentHashMap<String, List<String>>()
    private val firebaseModelCache = mutableMapOf<String, com.google.firebase.ai.GenerativeModel>()

    private fun getFirebaseModel(
        modelName: String,
        isLowDataMode: Boolean
    ): com.google.firebase.ai.GenerativeModel {
        val resolvedModel = modelName
            .takeIf { it.isNotBlank() && !it.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true) }
            ?: "gemini-3.8-flash"
        val cacheKey = if (isLowDataMode) "${resolvedModel}_lite" else resolvedModel
        return firebaseModelCache.getOrPut(cacheKey) {
            Firebase.ai.generativeModel(
                modelName = resolvedModel,
                generationConfig = generationConfig {
                    maxOutputTokens = if (isLowDataMode) 512 else 1800
                },
                systemInstruction = content {
                    text(
                        if (isLowDataMode) {
                            "KitMit Cloud AI (Token-Saver): answer concisely with clean Markdown."
                        } else {
                            "KitMit Cloud AI: deliver a clear, production-quality response using Markdown and tagged code blocks."
                        }
                    )
                }
            )
        }
    }

    suspend fun testProviderConnection(
        provider: ProviderConfig,
        testPrompt: String = "Reply OK"
    ): ConnectionTestResult {
        if (provider.id.isNotBlank()) {
            modelManager?.markTestingConnection(provider.id)
        }
        val result = ApiCompatibilityEngine.testConnection(
            provider = provider,
            httpClient = httpClient,
            testPrompt = testPrompt
        )
        if (provider.id.isNotBlank()) {
            modelManager?.recordConnectionTestResult(provider.id, result)
            if (result.success && result.discoveredModels.isNotEmpty()) {
                discoveredModelsCache[provider.id] = result.discoveredModels
            }
        }
        return result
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
                            "Selected AI provider is unavailable, disabled, or missing an API key."
                        } else {
                            "No Idea APIs configured or enabled. " +
                                "Add an AI provider in Settings, or switch to 'Final Prompt ⚡ Cloud AI'."
                        }
                    )
                )
            }
            ranked
        } else {
            resolveCandidatesWithoutManager(providers, manualProviderId, isFinalPromptMode)
                .getOrElse { return Result.failure(it) }
        }

        val failedNotes = mutableListOf<String>()
        val triedProviderIds = HashSet<String>()

        for (provider in candidates) {
            if (!triedProviderIds.add(provider.id)) continue

            // Skip unavailable external providers missing URL or API key
            if (provider.resolvedType != ProviderType.FIREBASE_AI &&
                (!ApiCompatibilityEngine.isValidHttpUrl(provider.baseUrl) || provider.apiKey.isBlank())
            ) {
                failedNotes.add("${provider.name} (unavailable: missing URL or API key)")
                continue
            }

            try {
                val (replyText, usedModel) = executeForProvider(
                    provider = provider,
                    prompt = prompt,
                    history = history,
                    isLowDataMode = isLowDataMode,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType
                )

                modelManager?.recordSuccess(provider.id)
                modelManager?.updateDiscoveredModel(provider.id, usedModel)

                val fallbackNote = when {
                    isFinalPromptMode -> "Answered by ${provider.name} (Final Cloud mode)"
                    failedNotes.isNotEmpty() ->
                        "Answered by ${provider.name} • Auto-switched after: ${failedNotes.joinToString("; ")}"
                    else -> ""
                }

                return Result.success(
                    AiGenerationResult(
                        content = replyText,
                        providerName = provider.name,
                        modelUsed = usedModel,
                        fallbackNote = fallbackNote.take(280)
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "Provider ${provider.name} timed out")
                modelManager?.recordFailure(provider.id, null, e, "timeout")
                failedNotes.add("${provider.name} (timeout)")
            } catch (e: ProviderFailureException) {
                val safeErr = ProviderCredentialVault.redactSecrets(e.message, listOf(provider.apiKey))
                Log.w(TAG, "Provider ${provider.name} failed (${e.statusCode})")
                modelManager?.recordFailure(provider.id, e.statusCode, e, safeErr)
                val tag = formatFailureTag(e.statusCode, safeErr)
                failedNotes.add("${provider.name} ($tag)")
            } catch (e: Exception) {
                val safeReason = ApiCompatibilityEngine.classifyExceptionMessage(e, listOf(provider.apiKey))
                Log.w(TAG, "Provider ${provider.name} error: $safeReason")
                modelManager?.recordFailure(provider.id, null, e, safeReason)
                failedNotes.add("${provider.name} (${safeReason.take(55)})")
            }
        }

        val summary = failedNotes.joinToString("\n• ", prefix = "All enabled AI providers failed:\n• ")
        return Result.failure(IllegalStateException(summary))
    }

    private fun resolveCandidatesWithoutManager(
        providers: List<ProviderConfig>,
        manualProviderId: String?,
        isFinalPromptMode: Boolean
    ): Result<List<ProviderConfig>> {
        return when {
            isFinalPromptMode -> {
                val cloud = providers.filter { it.resolvedType == ProviderType.FIREBASE_AI && it.active }
                    .sortedBy { it.priority }
                Result.success(cloud.ifEmpty { listOf(ModelManager.defaultCloudAiConfig()) })
            }

            manualProviderId != null -> {
                val manual = providers.firstOrNull { it.id == manualProviderId && it.active }
                    ?: return Result.failure(IllegalStateException("Selected AI provider was not found or is disabled."))
                Result.success(listOf(manual))
            }

            else -> {
                val ideaApis = providers
                    .filter { it.active && it.resolvedType != ProviderType.FIREBASE_AI }
                    .sortedWith(compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() })
                if (ideaApis.isEmpty()) {
                    Result.failure(
                        IllegalStateException(
                            "No Idea APIs configured yet. Add an AI provider in Settings, or switch to 'Final Prompt ⚡ Cloud AI'."
                        )
                    )
                } else {
                    Result.success(ideaApis)
                }
            }
        }
    }

    private suspend fun executeForProvider(
        provider: ProviderConfig,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray?,
        imageMimeType: String,
        maxTokensOverride: Int? = null
    ): Pair<String, String> {
        val protocol = ApiCompatibilityEngine.detectProtocol(provider)
        if (protocol == DetectedApiProtocol.FIREBASE_AI) {
            val resolvedModel = provider.modelName
                .takeIf { it.isNotBlank() && !it.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true) }
                ?: "gemini-3.8-flash"
            val text = invokeFirebaseAi(provider.copy(modelName = resolvedModel), prompt, history, isLowDataMode, imageBytes)
            return text to resolvedModel
        }

        // Resolve candidate models cleanly (explicit override -> cached/discovered -> provider fallback)
        val explicitModel = provider.modelName.trim()
            .takeIf { it.isNotBlank() && !it.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true) }

        val candidateModels = if (explicitModel != null) {
            listOf(explicitModel)
        } else {
            val cached = if (provider.id.isNotBlank()) discoveredModelsCache[provider.id].orEmpty() else emptyList()
            val discovered = if (cached.isNotEmpty()) {
                cached
            } else {
                val discoveryResult = ApiCompatibilityEngine.discoverModels(provider, httpClient)
                discoveryResult.exceptionOrNull()?.let { err ->
                    if (err is ProviderFailureException && err.statusCode in setOf(401, 403, 429)) {
                        throw err
                    }
                }
                val found = discoveryResult.getOrDefault(emptyList())
                if (found.isNotEmpty() && provider.id.isNotBlank()) {
                    discoveredModelsCache[provider.id] = found
                    modelManager?.updateDiscoveredModel(provider.id, found.first(), found)
                }
                found
            }
            val fallbacks = ApiCompatibilityEngine.inferFallbackModels(provider, protocol)
            (discovered.take(3) + fallbacks).distinct()
        }

        var lastModelFailure: Exception? = null
        for (modelId in candidateModels) {
            try {
                val text = ApiCompatibilityEngine.invokeAdaptedHttp(
                    provider = provider.copy(modelName = modelId),
                    protocol = protocol,
                    prompt = prompt,
                    history = history,
                    isLowDataMode = isLowDataMode,
                    httpClient = httpClient,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType,
                    maxTokensOverride = maxTokensOverride
                )
                return text to modelId
            } catch (e: ProviderFailureException) {
                lastModelFailure = e
                // Only retry another model ID on invalid-model / 404 / 400; fail immediately on auth, quota, or server errors
                if (e.statusCode !in setOf(400, 404, 422)) {
                    throw e
                }
            }
        }
        throw (lastModelFailure ?: ProviderFailureException(null, "No compatible model succeeded for ${provider.name}"))
    }

    private fun formatFailureTag(statusCode: Int?, safeMessage: String): String {
        return when (statusCode) {
            401 -> "401 invalid key"
            403 -> "403 forbidden"
            404 -> "404 endpoint/model not found"
            429 -> "429 rate-limit/quota"
            500, 502, 503, 504 -> "HTTP $statusCode server error"
            else -> if (statusCode != null) "HTTP $statusCode" else safeMessage.take(40)
        }
    }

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
            .ifEmpty { listOf(ModelManager.defaultCloudAiConfig()) }

        val controller = controllerProviderId?.let { id ->
            providers.firstOrNull { it.id == id && it.active }
        } ?: effectiveWorkers.first()

        val workerRoster = effectiveWorkers.joinToString("\n") { p ->
            "- id=\"${p.id}\", name=\"${p.name}\", model=\"${p.modelName}\", type=\"${p.resolvedType.label}\""
        }

        val maxSteps = if (isLowDataMode) 2 else 3
        val compactGoal = prompt.trim().take(1200)
        val plannerPrompt = """
            Split goal into 2-$maxSteps concise steps. Pick best worker id per step.
            Workers:
            $workerRoster
            Goal: $compactGoal
            Return JSON only: {"steps":[{"title":"...","instruction":"...","providerId":"id","reason":"..."}]}
        """.trimIndent()

        val controllerReply = try {
            val (reply, _) = executeForProvider(
                provider = controller,
                prompt = plannerPrompt,
                history = emptyList(),
                isLowDataMode = true,
                imageBytes = null,
                imageMimeType = "image/jpeg",
                maxTokensOverride = 320
            )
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
            .ifEmpty { listOf(ModelManager.defaultCloudAiConfig()) }

        val preferred = activeWorkers.firstOrNull { it.id == step.providerId }
        val candidates = buildList {
            if (preferred != null) add(preferred)
            activeWorkers.forEach { if (it.id != preferred?.id) add(it) }
        }.distinctBy { it.id }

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
                val (replyText, usedModel) = executeForProvider(
                    provider = worker,
                    prompt = stepPrompt,
                    history = emptyList(),
                    isLowDataMode = isLowDataMode,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType
                )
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
                        modelUsed = usedModel,
                        fallbackNote = note.take(280)
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                modelManager?.recordFailure(worker.id, null, e, "timeout")
                failedNotes.add("${worker.name} (timeout)")
            } catch (e: ProviderFailureException) {
                val safeErr = ProviderCredentialVault.redactSecrets(e.message, listOf(worker.apiKey))
                modelManager?.recordFailure(worker.id, e.statusCode, e, safeErr)
                failedNotes.add("${worker.name} (${formatFailureTag(e.statusCode, safeErr)})")
            } catch (e: Exception) {
                val shortReason = ApiCompatibilityEngine.classifyExceptionMessage(e, listOf(worker.apiKey))
                modelManager?.recordFailure(worker.id, null, e, shortReason)
                failedNotes.add("${worker.name} (${shortReason.take(40)})")
            }
        }
        return Result.failure(
            IllegalStateException("Step ${step.index + 1} paused: ${failedNotes.joinToString(", ")}")
        )
    }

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
        val list = workers.ifEmpty { listOf(ModelManager.defaultCloudAiConfig()) }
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

    private suspend fun invokeFirebaseAi(
        provider: ProviderConfig,
        prompt: String,
        history: List<ChatMessage>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null
    ): String {
        val model = getFirebaseModel(provider.modelName, isLowDataMode)
        val recentHistory = ApiCompatibilityEngine.sanitizeHistoryForRequest(history, prompt, isLowDataMode)
            .map { msg ->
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

    companion object {
        private const val TAG = "MultiAiRouter"
    }
}
