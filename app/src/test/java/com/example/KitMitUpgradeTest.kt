package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ApiCompatibilityEngine
import com.example.data.ai.DetectedApiProtocol
import com.example.data.ai.ModelManager
import com.example.data.ai.MultiAiRouter
import com.example.data.ai.ProviderCredentialVault
import com.example.data.local.KitMitDatabase
import com.example.data.model.ChatMessage
import com.example.data.model.ConnectionStatus
import com.example.data.model.FreeProviderPresets
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderConnectionState
import com.example.data.model.ProviderType
import com.example.data.repository.LocalRoomRepository
import com.example.data.repository.SessionPersistenceRepository
import com.example.ui.chat.MessageBubbleCard
import com.example.ui.providers.ApiSettingsScreen
import com.example.viewmodel.KitMitViewModel
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class KitMitUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: KitMitDatabase
    private lateinit var vault: ProviderCredentialVault
    private lateinit var repo: LocalRoomRepository
    private lateinit var modelManager: ModelManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("kitmit_provider_credentials", Context.MODE_PRIVATE)
            .edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, KitMitDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = ProviderCredentialVault(context)
        repo = LocalRoomRepository(db.kitMitDao(), vault)
        modelManager = ModelManager(repository = repo, dao = db.kitMitDao(), credentialVault = vault)
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun mockHttpClient(handler: (okhttp3.Request, String) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val reqBody = req.body?.let { body ->
                    val buf = Buffer()
                    body.writeTo(buf)
                    buf.readUtf8()
                }.orEmpty()
                handler(req, reqBody)
            })
            .build()
    }

    private fun jsonResponse(request: okhttp3.Request, code: Int, json: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error $code")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun sseResponse(request: okhttp3.Request, sseText: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(sseText.toResponseBody("text/event-stream; charset=utf-8".toMediaType()))
            .build()
    }

    // =========================================================================
    // 1. SIMPLIFIED ADD AI PROVIDER (3 FIELDS ONLY, NO MANDATORY MODEL INPUT)
    // =========================================================================

    @Test
    fun `simplified 3-field add provider saves without requiring model name input`() = runTest {
        val candidate = ProviderConfig(
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "test-dummy-gemini-key-9876",
            modelName = "", // Intentionally blank
            priority = 1L,
            active = true
        )

        val saved = modelManager.registerProvider("local", candidate).getOrThrow()
        assertEquals(ModelManager.AUTO_MODEL_MARKER, saved.modelName)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", saved.baseUrl)

        val observed = repo.observeProviders("local").first()
        assertEquals(1, observed.size)
        assertEquals("Gemini", observed[0].name)
        assertEquals("test-dummy-gemini-key-9876", observed[0].apiKey)
        // Verify credential was separated from Room plaintext column
        val rawEntity = db.kitMitDao().getProviderById(saved.id)!!
        assertEquals("", rawEntity.apiKey)
        assertEquals("test-dummy-gemini-key-9876", vault.getKey(saved.id))
    }

    @Test
    fun `add provider ui shows only 3 primary fields and saves without model field`() {
        var savedProvider: ProviderConfig? = null
        composeRule.setContent {
            MaterialTheme {
                ApiSettingsScreen(
                    providersState = UiState.Success(emptyList()),
                    bannerMessage = null,
                    onDismissBanner = {},
                    onSaveProvider = { cfg, done ->
                        savedProvider = cfg
                        done()
                    },
                    onToggleActive = { _, _ -> },
                    onMoveProvider = { _, _, _ -> },
                    onDeleteProvider = {},
                    onBackToChat = {}
                )
            }
        }

        composeRule.onNodeWithTag("add_provider_fab").performClick()
        composeRule.waitForIdle()

        // Only 3 primary inputs are visible; model input stays collapsed inside Advanced Settings
        composeRule.onNodeWithTag("provider_name_input").assertIsDisplayed()
        composeRule.onNodeWithTag("provider_baseurl_input").assertIsDisplayed()
        composeRule.onNodeWithTag("provider_apikey_input").assertIsDisplayed()
        composeRule.onAllNodesWithTag("provider_model_input").assertCountEquals(0)

        // Select Gemini Preset and enter only an API Key
        composeRule.onNodeWithTag("preset_chip_Gemini").performScrollTo().performClick()
        composeRule.onNodeWithTag("provider_apikey_input")
            .performScrollTo()
            .performTextInput("test-dummy-gemini-key-1234")
        composeRule.onNodeWithTag("save_provider_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        val nonNullSaved = savedProvider!!
        assertEquals("Gemini", nonNullSaved.name)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            nonNullSaved.baseUrl
        )
        assertEquals("test-dummy-gemini-key-1234", nonNullSaved.apiKey)
        assertEquals("", nonNullSaved.modelName)
    }

    @Test
    fun `editor test connection validates before saving and edit updates provider cleanly`() {
        val existing = ProviderConfig(
            id = "p_edit",
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "old-key-1234",
            priority = 1L,
            active = true
        )
        var updatedProvider: ProviderConfig? = null

        composeRule.setContent {
            MaterialTheme {
                ApiSettingsScreen(
                    providersState = UiState.Success(listOf(existing)),
                    bannerMessage = null,
                    onDismissBanner = {},
                    onSaveProvider = { cfg, done ->
                        updatedProvider = cfg
                        done()
                    },
                    onTestProvider = { candidate, cb ->
                        cb(
                            com.example.data.ai.ConnectionTestResult(
                                success = true,
                                statusCode = 200,
                                protocol = DetectedApiProtocol.GEMINI_OPENAI,
                                selectedModel = "gemini-2.5-flash",
                                message = "Connected (${candidate.name}) • Active model: gemini-2.5-flash"
                            )
                        )
                    },
                    onToggleActive = { _, _ -> },
                    onMoveProvider = { _, _, _ -> },
                    onDeleteProvider = {},
                    onBackToChat = {}
                )
            }
        }

        composeRule.onNodeWithTag("edit_provider_p_edit").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("provider_name_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("provider_name_input").performTextInput("Gemini Pro Slot")
        composeRule.onNodeWithTag("editor_test_connection_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("editor_test_result_card").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_test_result_title")
            .assertIsDisplayed()
            .assertTextContains("Connection Verified", substring = true)

        composeRule.onNodeWithTag("save_provider_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Gemini Pro Slot", updatedProvider?.name)
        assertEquals("gemini-2.5-flash", updatedProvider?.modelName)
    }

    // =========================================================================
    // 2. AUTOMATIC API COMPATIBILITY (URLS, PROTOCOLS, MODEL DISCOVERY, STREAMING)
    // =========================================================================

    @Test
    fun `url normalization handles trailing slashes and avoids duplicate chat completions paths`() {
        val openaiWithSlash = ProviderConfig(
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1/",
            apiKey = "sk-test-1234"
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ApiCompatibilityEngine.buildChatEndpoint(openaiWithSlash.baseUrl, DetectedApiProtocol.OPENAI_COMPATIBLE, "gpt-4o-mini")
        )

        val openaiAlreadyFull = ProviderConfig(
            name = "OpenAI Full",
            baseUrl = "https://api.openai.com/v1/chat/completions/",
            apiKey = "sk-test-1234"
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ApiCompatibilityEngine.buildChatEndpoint(openaiAlreadyFull.baseUrl, DetectedApiProtocol.OPENAI_COMPATIBLE, "gpt-4o-mini")
        )

        val geminiOpenAi = ProviderConfig(
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "AIza-test-1234"
        )
        assertEquals(DetectedApiProtocol.GEMINI_OPENAI, ApiCompatibilityEngine.detectProtocol(geminiOpenAi))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            ApiCompatibilityEngine.buildChatEndpoint(geminiOpenAi.baseUrl, DetectedApiProtocol.GEMINI_OPENAI, "gemini-2.5-flash")
        )
        val modelCandidates = ApiCompatibilityEngine.buildModelsEndpointCandidates(geminiOpenAi.baseUrl, DetectedApiProtocol.GEMINI_OPENAI)
        assertTrue(modelCandidates.contains("https://generativelanguage.googleapis.com/v1beta/openai/models"))

        val geminiNative = ProviderConfig(
            name = "Gemini Native",
            providerType = ProviderType.GEMINI_REST.name,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/",
            apiKey = "AIza-test-1234"
        )
        assertEquals(DetectedApiProtocol.GEMINI_NATIVE, ApiCompatibilityEngine.detectProtocol(geminiNative))
        val nativeUrl = ApiCompatibilityEngine.buildChatEndpoint(geminiNative.baseUrl, DetectedApiProtocol.GEMINI_NATIVE, "gemini-2.5-flash")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            nativeUrl
        )
        assertFalse(nativeUrl.contains("AIza-test-1234"))

        val anthropic = ProviderConfig(
            name = "Claude",
            baseUrl = "https://api.anthropic.com/v1/",
            apiKey = "sk-ant-test-1234"
        )
        assertEquals(DetectedApiProtocol.ANTHROPIC_NATIVE, ApiCompatibilityEngine.detectProtocol(anthropic))
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ApiCompatibilityEngine.buildChatEndpoint(anthropic.baseUrl, DetectedApiProtocol.ANTHROPIC_NATIVE, "claude-3-5-sonnet-latest")
        )
    }

    @Test
    fun `response parser decodes array content, sse streams, and strips duplicate user prompts`() {
        val arrayJson = """
            {"choices":[{"message":{"content":[{"type":"text","text":"হ্যালো! "},{"type":"text","text":"আমি সাহায্য করতে প্রস্তুত।"}]}}]}
        """.trimIndent()
        assertEquals(
            "হ্যালো! আমি সাহায্য করতে প্রস্তুত।",
            ApiCompatibilityEngine.parseChatResponse(arrayJson, protocol = DetectedApiProtocol.OPENAI_COMPATIBLE)
        )

        val ssePayload = """
            data: {"choices":[{"delta":{"content":"নমস্কার, "}}]}
            data: {"choices":[{"delta":{"content":"সব ঠিক আছে।"}}]}
            data: [DONE]
        """.trimIndent()
        assertEquals(
            "নমস্কার, সব ঠিক আছে।",
            ApiCompatibilityEngine.parseChatResponse(ssePayload, protocol = DetectedApiProtocol.OPENAI_COMPATIBLE)
        )

        val anthropicJson = """{"content":[{"type":"text","text":"Anthropic reply"}]}"""
        assertEquals(
            "Anthropic reply",
            ApiCompatibilityEngine.parseChatResponse(anthropicJson, protocol = DetectedApiProtocol.ANTHROPIC_NATIVE)
        )

        // Ensure trailing duplicate user message matching current prompt is removed
        val history = listOf(
            ChatMessage(id = "1", role = "user", content = "Hi"),
            ChatMessage(id = "2", role = "assistant", content = "Hello"),
            ChatMessage(id = "3", role = "user", content = "Hello, reply in Bengali.")
        )
        val cleaned = ApiCompatibilityEngine.sanitizeHistoryForRequest(
            history = history,
            currentPrompt = "Hello, reply in Bengali.",
            isLowDataMode = false
        )
        assertEquals(2, cleaned.size)
        assertEquals("Hello", cleaned.last().content)
    }

    // =========================================================================
    // 3. GEMINI PRESET & END-TO-END FLOW (UTF-8 BENGALI REPLY & FALLBACK)
    // =========================================================================

    @Test
    fun `gemini preset auto-discovers models and replies in Bengali via OpenAI compatible endpoint`() = runTest {
        val geminiPreset = FreeProviderPresets.all.first { it.providerName == "Gemini" }
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/", geminiPreset.baseUrl)

        val provider = modelManager.registerProvider(
            "local",
            ProviderConfig(
                name = geminiPreset.providerName,
                providerType = geminiPreset.providerType.name,
                baseUrl = geminiPreset.baseUrl,
                apiKey = "test-dummy-gemini-key-bengali",
                modelName = geminiPreset.modelName,
                priority = 1L,
                active = true
            )
        ).getOrThrow()

        val observedUrls = mutableListOf<String>()
        val client = mockHttpClient { req, _ ->
            val url = req.url.toString()
            observedUrls.add(url)
            assertEquals("Bearer test-dummy-gemini-key-bengali", req.header("Authorization"))
            when {
                url == "https://generativelanguage.googleapis.com/v1beta/openai/models" -> {
                    jsonResponse(
                        req,
                        200,
                        """{"data":[{"id":"models/text-embedding-004"},{"id":"models/gemini-2.5-flash"}]}"""
                    )
                }
                url == "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions" -> {
                    jsonResponse(
                        req,
                        200,
                        """{"choices":[{"message":{"content":"হ্যালো! আমি বাংলায় উত্তর দিচ্ছি। আপনার কী সাহায্য লাগবে?"}}]}"""
                    )
                }
                else -> jsonResponse(req, 404, """{"error":{"message":"Not found: $url"}}""")
            }
        }

        val router = MultiAiRouter(modelManager = modelManager, customHttpClient = client)
        val result = router.generateReply(
            prompt = "Hello, reply in Bengali.",
            history = emptyList(),
            providers = listOf(provider),
            manualProviderId = null,
            isFinalPromptMode = false
        ).getOrThrow()

        assertEquals("Gemini", result.providerName)
        assertEquals("gemini-2.5-flash", result.modelUsed)
        assertTrue(result.content.contains("বাংলায়"))
        assertTrue(observedUrls.contains("https://generativelanguage.googleapis.com/v1beta/openai/models"))
        assertTrue(observedUrls.contains("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
    }

    @Test
    fun `gemini preset still succeeds using internal fallback models when discovery endpoint is 404`() = runTest {
        val provider = ProviderConfig(
            id = "gem_fallback",
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "test-dummy-key",
            modelName = "",
            priority = 1L,
            active = true
        )

        val attemptedModels = mutableListOf<String>()
        val client = mockHttpClient { req, body ->
            val url = req.url.toString()
            if (url.endsWith("/models")) {
                jsonResponse(req, 404, """{"error":{"message":"Models endpoint disabled"}}""")
            } else {
                val model = org.json.JSONObject(body).optString("model")
                attemptedModels.add(model)
                jsonResponse(req, 200, """{"choices":[{"message":{"content":"ওকে, ঠিক আছে!"}}]}""")
            }
        }

        val router = MultiAiRouter(modelManager = modelManager, customHttpClient = client)
        val reply = router.generateReply(
            prompt = "Hello, reply in Bengali.",
            history = emptyList(),
            providers = listOf(provider),
            manualProviderId = null,
            isFinalPromptMode = false
        ).getOrThrow()

        assertTrue(attemptedModels.isNotEmpty())
        assertEquals("gemini-2.5-flash", reply.modelUsed)
        assertEquals("ওকে, ঠিক আছে!", reply.content)
    }

    // =========================================================================
    // 4. TEST CONNECTION ACCURACY (401, 403, 404, 429, QUOTA, VERIFIED 200)
    // =========================================================================

    @Test
    fun `test connection classifies 401 404 429 invalid inputs and real success without false positives`() = runTest {
        val baseProvider = ProviderConfig(
            id = "p_test",
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "test-dummy-secret-9999",
            modelName = "",
            priority = 1L,
            active = true
        )

        // Bad endpoint
        val badUrlRes = MultiAiRouter(modelManager).testProviderConnection(
            baseProvider.copy(baseUrl = "not-a-valid-url")
        )
        assertFalse(badUrlRes.success)
        assertTrue(badUrlRes.message.contains("Invalid", ignoreCase = true))

        // Missing API key
        val noKeyRes = MultiAiRouter(modelManager).testProviderConnection(
            baseProvider.copy(apiKey = "")
        )
        assertFalse(noKeyRes.success)
        assertTrue(
            noKeyRes.message.contains("API key", ignoreCase = true) &&
                noKeyRes.message.contains("missing", ignoreCase = true)
        )

        // 401 Auth failure -> never falsely reports success
        val client401 = mockHttpClient { req, _ ->
            jsonResponse(req, 401, """{"error":{"message":"Invalid API key provided: test-dummy-secret-9999"}}""")
        }
        val res401 = MultiAiRouter(modelManager, client401).testProviderConnection(baseProvider)
        assertFalse(res401.success)
        assertEquals(401, res401.statusCode)
        assertTrue(res401.message.contains("Authentication failed", ignoreCase = true))
        // Secret must be redacted from message
        assertFalse(res401.message.contains("test-dummy-secret-9999"))
        assertEquals(ConnectionStatus.FAILED, modelManager.connectionStates.value[baseProvider.id]?.status)

        // 429 Rate limit / quota failure
        val client429 = mockHttpClient { req, _ ->
            jsonResponse(req, 429, """{"error":{"message":"Quota exceeded for free tier"}}""")
        }
        val res429 = MultiAiRouter(modelManager, client429).testProviderConnection(baseProvider)
        assertFalse(res429.success)
        assertEquals(429, res429.statusCode)
        assertTrue(res429.message.contains("Quota", ignoreCase = true) || res429.message.contains("429"))

        // 404 Unsupported endpoint / invalid model ID
        val client404 = mockHttpClient { req, _ ->
            jsonResponse(req, 404, """{"error":{"message":"Requested endpoint not found"}}""")
        }
        val res404 = MultiAiRouter(modelManager, client404).testProviderConnection(baseProvider)
        assertFalse(res404.success)
        assertEquals(404, res404.statusCode)
        assertTrue(res404.message.contains("404") || res404.message.contains("not found", ignoreCase = true))

        // Verified 200 success on /models + /chat/completions
        val client200 = mockHttpClient { req, _ ->
            if (req.url.toString().endsWith("/models")) {
                jsonResponse(req, 200, """{"data":[{"id":"gemini-2.5-flash"}]}""")
            } else {
                jsonResponse(req, 200, """{"choices":[{"message":{"content":"হ্যালো!"}}]}""")
            }
        }
        val res200 = MultiAiRouter(modelManager, client200).testProviderConnection(baseProvider)
        assertTrue(res200.success)
        assertEquals(200, res200.statusCode)
        assertEquals("gemini-2.5-flash", res200.selectedModel)
        assertEquals(ConnectionStatus.CONNECTED, modelManager.connectionStates.value[baseProvider.id]?.status)
    }

    // =========================================================================
    // 5. SMART AUTO-SWITCH (MULTI-PROVIDER FAILOVER, NO INFINITE LOOPS, SKIP DISABLED)
    // =========================================================================

    @Test
    fun `smart auto-switch skips disabled providers switches across 429 500 timeout and prevents infinite loops`() = runTest {
        val disabledP1 = ProviderConfig(
            id = "p_disabled",
            name = "Disabled AI",
            baseUrl = "https://disabled.example.com/v1",
            apiKey = "key-disabled",
            priority = 1L,
            active = false
        )
        val rateLimitedP2 = ProviderConfig(
            id = "p_429",
            name = "Groq",
            baseUrl = "https://groq.example.com/v1",
            apiKey = "key-groq",
            modelName = "llama-3.3-70b-versatile",
            priority = 2L,
            active = true
        )
        val timeoutP3 = ProviderConfig(
            id = "p_timeout",
            name = "Mistral",
            baseUrl = "https://mistral.example.com/v1",
            apiKey = "key-mistral",
            modelName = "mistral-small",
            priority = 3L,
            active = true
        )
        val healthyP4 = ProviderConfig(
            id = "p_gemini",
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "key-gemini",
            modelName = "gemini-2.5-flash",
            priority = 4L,
            active = true
        )

        val callCounts = mutableMapOf<String, Int>()
        val client = mockHttpClient { req, _ ->
            val host = req.url.host
            callCounts[host] = (callCounts[host] ?: 0) + 1
            when (host) {
                "disabled.example.com" -> error("Disabled provider must never be called!")
                "groq.example.com" -> jsonResponse(req, 429, """{"error":{"message":"Rate limit hit"}}""")
                "mistral.example.com" -> throw SocketTimeoutException("Read timed out")
                "generativelanguage.googleapis.com" ->
                    jsonResponse(req, 200, """{"choices":[{"message":{"content":"অটো-সুইচ সফল!"}}]}""")
                else -> jsonResponse(req, 500, """{"error":{"message":"Server error"}}""")
            }
        }

        val router = MultiAiRouter(modelManager = modelManager, customHttpClient = client)
        val result = router.generateReply(
            prompt = "Test failover",
            history = emptyList(),
            providers = listOf(disabledP1, rateLimitedP2, timeoutP3, healthyP4),
            manualProviderId = null,
            isFinalPromptMode = false
        ).getOrThrow()

        assertEquals("Gemini", result.providerName)
        assertEquals("gemini-2.5-flash", result.modelUsed)
        assertEquals("অটো-সুইচ সফল!", result.content)
        assertTrue(result.fallbackNote.contains("Auto-switched"))
        assertNull(callCounts["disabled.example.com"])
        assertEquals(1, callCounts["groq.example.com"])
        assertEquals(1, callCounts["mistral.example.com"])
        assertEquals(1, callCounts["generativelanguage.googleapis.com"])

        // When ALL active providers fail (500/401), router stops after trying each once (no infinite loop)
        val totalCallsOnAllFail = AtomicInteger(0)
        val allFailClient = mockHttpClient { req, _ ->
            totalCallsOnAllFail.incrementAndGet()
            jsonResponse(req, 503, """{"error":{"message":"Overloaded"}}""")
        }
        val failingRouter = MultiAiRouter(modelManager = modelManager, customHttpClient = allFailClient)
        val failedResult = failingRouter.generateReply(
            prompt = "Should fail cleanly",
            history = emptyList(),
            providers = listOf(rateLimitedP2, timeoutP3),
            manualProviderId = null,
            isFinalPromptMode = false
        )
        assertTrue(failedResult.isFailure)
        assertEquals(2, totalCallsOnAllFail.get())
    }

    // =========================================================================
    // 6. DELETE PROVIDER (CONFIRMATION DIALOG, CLEANUP, PRESERVES OTHER PROVIDERS)
    // =========================================================================

    @Test
    fun `delete provider confirmation dialog requires confirm and cancels safely in ui`() {
        val p1 = ProviderConfig(
            id = "p1",
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "sk-gemini-1234",
            priority = 1L,
            active = true
        )
        val p2 = ProviderConfig(
            id = "p2",
            name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            apiKey = "gsk_groq_5678",
            priority = 2L,
            active = true
        )
        val deletedIds = mutableListOf<String>()

        composeRule.setContent {
            MaterialTheme {
                ApiSettingsScreen(
                    providersState = UiState.Success(listOf(p1, p2)),
                    connectionStates = mapOf(
                        "p1" to ProviderConnectionState(
                            status = ConnectionStatus.CONNECTED,
                            activeModel = "gemini-2.5-flash",
                            message = "Connected cleanly"
                        )
                    ),
                    bannerMessage = null,
                    onDismissBanner = {},
                    onSaveProvider = { _, _ -> },
                    onToggleActive = { _, _ -> },
                    onMoveProvider = { _, _, _ -> },
                    onDeleteProvider = { deletedIds.add(it) },
                    onBackToChat = {}
                )
            }
        }

        // Verify provider count, masked API key, and Connected badge
        composeRule.onNodeWithTag("provider_count_subtitle").assertTextContains("2 AI Providers", substring = true)
        composeRule.onNodeWithTag("masked_key_p1").assertTextContains("••••1234", substring = true)
        composeRule.onNodeWithTag("connection_status_p1").assertTextContains("Connected", substring = false)

        // Tap Delete on p1 -> Cancel -> NOT deleted
        composeRule.onNodeWithTag("delete_provider_p1").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_delete_cancel").performClick()
        assertTrue(deletedIds.isEmpty())

        // Tap Delete on p1 -> Confirm -> deleted
        composeRule.onNodeWithTag("delete_provider_p1").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_delete_button").performClick()
        assertEquals(listOf("p1"), deletedIds)
    }

    // =========================================================================
    // 7. CHAT MESSAGE COPY (LONG-PRESS SELECTIONCONTAINER + DEDICATED COPY BUTTONS)
    // =========================================================================

    @Test
    fun `chat messages support selectable text and copy buttons preserve UTF-8 newlines for user and AI`() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val userText = "প্রথম লাইন\nSecond line question"
        val aiText = "উত্তর:\n১. ধাপ এক\n\n```kotlin\nfun ok() = true\n```"

        val feedbackEvents = mutableListOf<String>()

        composeRule.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    MessageBubbleCard(
                        message = ChatMessage(id = "u1", role = "user", content = userText),
                        onUseAsFinalPrompt = {},
                        onDownloadCode = { _, _ -> },
                        onRunWebApp = { _, _ -> },
                        onExportPdf = {},
                        onCopiedFeedback = { feedbackEvents.add(it) }
                    )
                    MessageBubbleCard(
                        message = ChatMessage(
                            id = "a1",
                            role = "assistant",
                            content = aiText,
                            providerName = "Gemini",
                            modelUsed = "gemini-2.5-flash"
                        ),
                        onUseAsFinalPrompt = {},
                        onDownloadCode = { _, _ -> },
                        onRunWebApp = { _, _ -> },
                        onExportPdf = {},
                        onCopiedFeedback = { feedbackEvents.add(it) }
                    )
                }
            }
        }

        // Copy user message and verify clipboard + feedback
        composeRule.onNodeWithTag("copy_user_message_u1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(userText, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(feedbackEvents.contains("Copied"))

        // Copy AI message and verify exact markdown/Bengali/newline preservation + Copied label
        composeRule.onNodeWithTag("copy_full_message_a1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(aiText, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        composeRule.onNodeWithTag("copy_full_message_a1").assertTextContains("Copied", substring = true)

        // Selectable text nodes remain rendered cleanly inside SelectionContainer
        composeRule.onNodeWithTag("user_message_text_u1").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_message_selectable_a1").assertIsDisplayed()
        composeRule.onNodeWithText("Hello", substring = false).assertDoesNotExist()
        assertFalse(hasSetTextAction().description.isBlank())
    }

    // =========================================================================
    // 8. SECRET REDACTION & VAULT MASKING
    // =========================================================================

    @Test
    fun `credential vault masks reveals redacts and isolates API keys securely`() {
        val sampleKey = "AIzaDummySecretKey1234567890ABCD"
        assertEquals("••••ABCD", ProviderCredentialVault.maskApiKey(sampleKey))

        vault.saveKey("prov_sec_1", sampleKey)
        assertEquals(sampleKey, vault.getKey("prov_sec_1"))

        val redacted = ProviderCredentialVault.redactSecrets(
            "Request failed for https://generativelanguage.googleapis.com/v1beta/models?key=$sampleKey with Bearer sk-proj-999988887777",
            listOf(sampleKey)
        )
        assertFalse(redacted.contains(sampleKey))
        assertFalse(redacted.contains("sk-proj-999988887777"))

        vault.deleteKey("prov_sec_1")
        assertEquals("", vault.getKey("prov_sec_1"))
    }

    @Test
    fun `token saver enforces strict history char caps and lightweight output token limits`() = runTest {
        val longHistory = (1..10).map { idx ->
            ChatMessage(
                id = "h$idx",
                role = if (idx % 2 == 0) "assistant" else "user",
                content = "M$idx-" + "x".repeat(2200)
            )
        }
        val normalHistory = ApiCompatibilityEngine.sanitizeHistoryForRequest(
            history = longHistory,
            currentPrompt = "Current question",
            isLowDataMode = false
        )
        assertTrue(normalHistory.size <= 6)
        assertTrue(normalHistory.sumOf { it.content.length } <= 4506)

        val lowDataHistory = ApiCompatibilityEngine.sanitizeHistoryForRequest(
            history = longHistory,
            currentPrompt = "Current question",
            isLowDataMode = true
        )
        assertTrue(lowDataHistory.size <= 4)
        assertTrue(lowDataHistory.sumOf { it.content.length } <= 1506)

        val normalPayload = ApiCompatibilityEngine.buildOpenAiPayload(
            modelName = "gemini-2.5-flash",
            prompt = "Hi",
            history = emptyList(),
            isLowDataMode = false
        )
        assertEquals(1536, normalPayload.getInt("max_tokens"))

        val lowDataPayload = ApiCompatibilityEngine.buildOpenAiPayload(
            modelName = "gemini-2.5-flash",
            prompt = "Hi",
            history = emptyList(),
            isLowDataMode = true
        )
        assertEquals(512, lowDataPayload.getInt("max_tokens"))

        var testMaxTokens = -1
        val testClient = mockHttpClient { req, body ->
            if (req.url.toString().endsWith("/models")) {
                jsonResponse(req, 200, """{"data":[{"id":"gemini-2.5-flash"}]}""")
            } else {
                testMaxTokens = org.json.JSONObject(body).optInt("max_tokens", -1)
                jsonResponse(req, 200, """{"choices":[{"message":{"content":"OK"}}]}""")
            }
        }
        val res = MultiAiRouter(modelManager, testClient).testProviderConnection(
            ProviderConfig(
                id = "p_tok",
                name = "Gemini",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
                apiKey = "dummy-key-1234",
                active = true
            )
        )
        assertTrue(res.success)
        assertEquals(24, testMaxTokens)
    }
}
