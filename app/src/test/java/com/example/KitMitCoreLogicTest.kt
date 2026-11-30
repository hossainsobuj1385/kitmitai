package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ModelManager
import com.example.data.ai.MultiAiRouter
import com.example.data.local.CheckpointStatus
import com.example.data.local.KitMitDatabase
import com.example.data.local.PlannedStep
import com.example.data.local.TaskCheckpoint
import com.example.data.local.TaskCheckpointStore
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.example.data.repository.LocalRoomRepository
import com.example.data.repository.PersistedSessionContext
import com.example.data.repository.SessionPersistenceRepository
import com.example.ui.components.MarkdownBlock
import com.example.ui.components.assembleRunnableHtml
import com.example.ui.components.isRunnableWebCode
import com.example.ui.components.normalizeSafeHttpUrl
import com.example.ui.components.parseMarkdownBlocks
import com.example.ui.components.suggestedFileNameForLanguage
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemePreferencesRepository
import com.example.util.PdfExportService
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.viewmodel.ExecutionMode
import com.example.viewmodel.KitMitViewModel
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.net.UnknownHostException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KitMitCoreLogicTest {

    private lateinit var context: Context
    private lateinit var db: KitMitDatabase
    private lateinit var repo: LocalRoomRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, KitMitDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LocalRoomRepository(db.kitMitDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `idea mode keeps cloud ai idle when no external idea api is active`() = runTest {
        val cloudOnly = ProviderConfig(
            id = "cloud_1",
            name = "KitMit Cloud AI",
            providerType = ProviderType.FIREBASE_AI.name,
            modelName = "gemini-3.8-flash",
            priority = 1L,
            active = true
        )
        val router = MultiAiRouter()
        val result = router.generateReply(
            prompt = "Brainstorm an app idea",
            history = emptyList(),
            providers = listOf(cloudOnly),
            manualProviderId = null,
            isFinalPromptMode = false
        )
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("No Idea APIs", ignoreCase = true))
    }

    @Test
    fun `markdown parser extracts code blocks and maps file extensions`() {
        val md = """
            Here is Kotlin code:
            ```kotlin
            fun greet() = println("Hi")
            ```
            And Python:
            ```python
            print("Hello")
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertEquals(4, blocks.size)
        val ktBlock = blocks[1] as MarkdownBlock.Code
        val pyBlock = blocks[3] as MarkdownBlock.Code
        assertEquals("kotlin", ktBlock.language)
        assertEquals("kitmit_code_2.kt", suggestedFileNameForLanguage(ktBlock.language, 1))
        assertEquals("kitmit_code_4.py", suggestedFileNameForLanguage(pyBlock.language, 3))
    }

    @Test
    fun `conversation text export formats user and assistant turns cleanly`() {
        val session = ChatSession(id = "s1", title = "Kotlin Flow Retry")
        val messages = listOf(
            ChatMessage(id = "m1", sessionId = "s1", role = "user", content = "Write retry code"),
            ChatMessage(
                id = "m2",
                sessionId = "s1",
                role = "assistant",
                content = "Use exponential backoff.",
                providerName = "Gemini 1",
                modelUsed = "gemini-2.5-flash"
            )
        )
        val text = PdfExportService.formatConversationAsText(session, messages)
        assertTrue(text.contains("Kotlin Flow Retry"))
        assertTrue(text.contains("[YOU]"))
        assertTrue(text.contains("[KITMIT AI (Gemini 1 • gemini-2.5-flash)]"))
        assertTrue(text.contains("Use exponential backoff."))
        val suggested = PdfExportService.suggestedExportFileName(session, "txt")
        assertTrue(suggested.startsWith("kotlin_flow_retry_"))
        assertTrue(suggested.endsWith(".txt"))
    }

    @Test
    fun `local room repository persists providers, sessions, and search previews`() = runTest {
        repo.saveProvider(
            "local",
            ProviderConfig(
                name = "Gemini 1",
                providerType = ProviderType.GEMINI_REST.name,
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                apiKey = "test-key",
                modelName = "gemini-2.5-flash",
                priority = 1L,
                active = true
            )
        ).getOrThrow()

        val providers = repo.observeProviders("local").first()
        assertEquals(1, providers.size)
        assertEquals("Gemini 1", providers.first().name)

        val sessionId = repo.createSessionWithUserMessage("local", "Build FastAPI CRUD").getOrThrow()
        repo.appendMessageToSession(
            userId = "local",
            sessionId = sessionId,
            role = "assistant",
            content = "Here is FastAPI code",
            providerName = "Gemini 1",
            modelUsed = "gemini-2.5-flash"
        ).getOrThrow()

        val sessions = repo.observeSessions("local").first()
        assertEquals(1, sessions.size)
        assertEquals("Build FastAPI CRUD", sessions.first().title)
        assertEquals("gemini-2.5-flash", sessions.first().lastModelUsed)

        val msgs = repo.observeMessages("local", sessionId).first()
        assertEquals(2, msgs.size)
    }

    @Test
    fun `local room repository allows adding more than 10 providers with priority above 10`() = runTest {
        repeat(12) { idx ->
            val num = idx + 1
            repo.saveProvider(
                "local",
                ProviderConfig(
                    name = "Model $num",
                    providerType = ProviderType.OPENAI_COMPATIBLE.name,
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = "key-$num",
                    modelName = "gpt-4o-mini",
                    priority = num.toLong(),
                    active = true
                )
            ).getOrThrow()
        }

        val providers = repo.observeProviders("local").first()
        assertEquals(12, providers.size)
        assertEquals(12L, providers.last().priority)
        assertEquals("Model 12", providers.last().name)
    }

    @Test
    fun `theme preferences repository saves and restores mode, palette, lowDataMode, and controllerProviderId`() = runTest {
        val themeRepo = ThemePreferencesRepository(context)
        themeRepo.setThemeMode(ThemeMode.DARK)
        themeRepo.setColorPalette(AppColorPalette.INDIGO_VIOLET)
        themeRepo.setLowDataMode(true)
        themeRepo.setControllerProviderId("ctrl_provider_7")

        val settings = themeRepo.settingsFlow.first()
        assertEquals(ThemeMode.DARK, settings.mode)
        assertEquals(AppColorPalette.INDIGO_VIOLET, settings.palette)
        assertTrue(settings.lowDataMode)
        assertEquals("ctrl_provider_7", settings.controllerProviderId)

        themeRepo.setControllerProviderId(null)
        assertNull(themeRepo.settingsFlow.first().controllerProviderId)
    }

    @Test
    fun `task checkpoint store saves, restores step progress, and clears atomically`() = runTest {
        val store = TaskCheckpointStore(context)
        store.clear()

        val checkpoint = TaskCheckpoint(
            taskId = "task_abc",
            userId = "user_1",
            sessionId = "sess_1",
            originalPrompt = "Build a portfolio site",
            executionMode = "GUIDED_STEPS",
            manualProviderId = null,
            controllerProviderId = "p_ctrl",
            steps = listOf(
                PlannedStep(
                    index = 0,
                    title = "Plan Layout",
                    instruction = "Outline sections",
                    providerId = "p1",
                    providerName = "Gemini 1",
                    reason = "Fast planner",
                    completedOutput = "Hero, About, Contact"
                ),
                PlannedStep(
                    index = 1,
                    title = "Write HTML",
                    instruction = "Generate single file HTML",
                    providerId = "p2",
                    providerName = "ChatGPT",
                    reason = "Strong coding",
                    completedOutput = null
                )
            ),
            currentStepIndex = 1,
            status = CheckpointStatus.PAUSED_ERROR,
            lastError = "Network dropped"
        )

        store.save(checkpoint)
        assertNull(store.loadForUser("other_user"))

        val loaded = store.loadForUser("user_1")!!
        assertEquals("task_abc", loaded.taskId)
        assertEquals(1, loaded.currentStepIndex)
        assertEquals(CheckpointStatus.PAUSED_ERROR, loaded.status)
        assertEquals("p_ctrl", loaded.controllerProviderId)
        assertEquals("Hero, About, Contact", loaded.steps[0].completedOutput)
        assertNull(loaded.steps[1].completedOutput)

        store.clear()
        assertNull(store.loadForUser("user_1"))
    }

    @Test
    fun `multi ai router parses controller JSON plan and builds deterministic fallback plan`() {
        val router = MultiAiRouter()
        val workers = listOf(
            ProviderConfig(id = "p1", name = "Gemini 1", modelName = "gemini-2.5-flash", priority = 1L, active = true),
            ProviderConfig(id = "p2", name = "ChatGPT", modelName = "gpt-4o-mini", priority = 2L, active = true),
            ProviderConfig(id = "p3", name = "Cloud AI", modelName = "gemini-3.8-flash", priority = 3L, active = true)
        )

        val rawJson = """
            ```json
            {"steps":[
              {"title":"Architecture","instruction":"Design schema","providerId":"p1","reason":"Best planner"},
              {"title":"Code","instruction":"Write Compose UI","providerId":"p2","reason":"Clean coder"},
              {"title":"Ignored 4th","instruction":"Extra","providerId":"p3","reason":"Skip"}
            ]}
            ```
        """.trimIndent()

        val parsed = router.parsePlannedStepsJson(rawJson, workers, maxSteps = 2)
        assertEquals(2, parsed.size)
        assertEquals("p1", parsed[0].providerId)
        assertEquals("ChatGPT", parsed[1].providerName)

        val fallback = router.buildDeterministicFallbackPlan("Make a calculator", workers, maxSteps = 3)
        assertEquals(3, fallback.size)
        assertEquals("p1", fallback[0].providerId)
        assertEquals("p2", fallback[1].providerId)
        assertEquals("p3", fallback[2].providerId)
    }

    @Test
    fun `web runner helpers assemble html bundles and validate safe http urls`() {
        val md = """
            ```html
            <div id="app">Hello</div>
            ```
            ```css
            body { color: red; }
            ```
            ```javascript
            console.log("ready");
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        val htmlBlock = blocks[0] as MarkdownBlock.Code
        assertTrue(isRunnableWebCode(htmlBlock.language, htmlBlock.code))
        assertFalse(isRunnableWebCode("kotlin", "fun main() {}"))

        val assembled = assembleRunnableHtml(blocks, 0)
        assertTrue(assembled.contains("<!DOCTYPE html>"))
        assertTrue(assembled.contains("body { color: red; }"))
        assertTrue(assembled.contains("console.log(\"ready\");"))

        assertEquals("https://example.com", normalizeSafeHttpUrl("example.com"))
        assertEquals("https://kitmit.ai/app", normalizeSafeHttpUrl("https://kitmit.ai/app"))
        assertNull(normalizeSafeHttpUrl("javascript:alert(1)"))
        assertNull(normalizeSafeHttpUrl("file:///etc/passwd"))
        assertNull(normalizeSafeHttpUrl("   "))
    }

    @Test
    fun `pdf export cache cleanup removes old files and keeps storage bounded`() = runTest {
        val exportsDir = java.io.File(context.cacheDir, "exports").apply { mkdirs() }
        exportsDir.listFiles()?.forEach { it.delete() }
        repeat(4) { idx ->
            val file = java.io.File(exportsDir, "test_export_$idx.txt")
            file.writeText("sample-$idx")
            file.setLastModified(System.currentTimeMillis() - (idx * 10_000L))
        }

        val deleted = PdfExportService.cleanupExportCache(
            context = context,
            maxAgeMillis = 3_600_000L,
            maxFilesToKeep = 2
        )
        assertEquals(2, deleted)
        assertEquals(2, exportsDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `session persistence repository saves and restores active chat index and model context`() = runTest {
        val persistenceRepo = SessionPersistenceRepository(db.kitMitDao())

        val s1 = repo.createSessionWithUserMessage("local", "First Chat").getOrThrow()
        val s2 = repo.createSessionWithUserMessage("local", "Second Chat").getOrThrow()
        val sessions = repo.observeSessions("local").first()

        persistenceRepo.saveActiveChatContext(
            userId = "local",
            activeSessionId = s1,
            activeSessionIndex = 1,
            selectedProviderId = "gemini_2",
            controllerProviderId = "ctrl_1",
            executionMode = ExecutionMode.GUIDED_STEPS.name,
            activeModelContext = "Gemini 2 (gemini-2.5-flash)"
        ).getOrThrow()

        val loaded = persistenceRepo.loadPersistedContext("local")!!
        assertEquals(s1, loaded.activeSessionId)
        assertEquals(1, loaded.activeSessionIndex)
        assertEquals("gemini_2", loaded.selectedProviderId)
        assertEquals("ctrl_1", loaded.controllerProviderId)
        assertEquals(ExecutionMode.GUIDED_STEPS.name, loaded.executionMode)
        assertEquals("Gemini 2 (gemini-2.5-flash)", loaded.activeModelContext)

        assertEquals(s1, SessionPersistenceRepository.resolveRestoredSessionId(sessions, loaded))

        // Verify fallback to activeSessionIndex when saved ID is no longer matched directly
        val indexFallback = PersistedSessionContext(
            userId = "local",
            activeSessionId = "missing_id",
            activeSessionIndex = 0
        )
        assertEquals(sessions[0].id, SessionPersistenceRepository.resolveRestoredSessionId(sessions, indexFallback))
        assertTrue(s2.isNotBlank())
    }

    @Test
    fun `model manager handles registration, priority ordering, and connectivity-safe failure tracking`() = runTest {
        val dao = db.kitMitDao()
        val modelManager = ModelManager(repository = repo, dao = dao)

        val p1 = ProviderConfig(
            id = "p1",
            name = "Gemini 1",
            providerType = ProviderType.GEMINI_REST.name,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            apiKey = "k1",
            modelName = "gemini-2.5-flash",
            priority = 1L,
            active = true
        )
        val p2 = ProviderConfig(
            id = "p2",
            name = "ChatGPT",
            providerType = ProviderType.OPENAI_COMPATIBLE.name,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "k2",
            modelName = "gpt-4o-mini",
            priority = 2L,
            active = true
        )

        modelManager.registerProvider("local", p1).getOrThrow()
        modelManager.registerProvider("local", p2, listOf(p1)).getOrThrow()
        assertEquals(3L, modelManager.nextAvailablePriority(listOf(p1, p2)))

        // HTTP 429 cooldown pushes p1 behind p2 and persists in Room
        val t0 = 1_000_000L
        modelManager.recordFailure("p1", statusCode = 429, errorMessage = "Rate limit", nowMillis = t0)
        val rankedAfter429 = modelManager.resolveOrderedCandidates(
            providers = listOf(p1, p2),
            manualProviderId = null,
            isFinalPromptMode = false,
            nowMillis = t0 + 5_000L
        )
        assertEquals(listOf("p2", "p1"), rankedAfter429.map { it.id })

        // Reloading fresh ModelManager restores Room failure state
        val reloadedManager = ModelManager(repository = repo, dao = dao)
        reloadedManager.loadPersistedHealth()
        assertEquals(1, reloadedManager.healthState.value["p1"]?.consecutiveFailures)

        // Connectivity interruption does NOT penalize provider or increment API failure count
        reloadedManager.recordFailure(
            providerId = "p2",
            statusCode = null,
            error = UnknownHostException("api.openai.com"),
            errorMessage = "Unable to resolve host",
            nowMillis = t0 + 6_000L
        )
        val p2Health = reloadedManager.healthState.value["p2"]!!
        assertTrue(p2Health.networkInterrupted)
        assertEquals(0, p2Health.consecutiveFailures)

        // When internet returns, connectivity interruption flag clears cleanly
        reloadedManager.onConnectivityRestored(nowMillis = t0 + 10_000L)
        assertFalse(reloadedManager.healthState.value["p2"]!!.networkInterrupted)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `viewmodel automatically restores persisted active chat messages and model context upon reload`() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val store = ViewModelStore()
        try {
            val dao = db.kitMitDao()
            val persistenceRepo = SessionPersistenceRepository(dao)
            val modelManager = ModelManager(repository = repo, dao = dao)

            val sessionId = repo.createSessionWithUserMessage("local", "Build offline notes app").getOrThrow()
            repo.appendMessageToSession(
                userId = "local",
                sessionId = sessionId,
                role = "assistant",
                content = "Use Room + Compose.",
                providerName = "Gemini 1",
                modelUsed = "gemini-2.5-flash"
            ).getOrThrow()

            persistenceRepo.saveActiveChatContext(
                userId = "local",
                activeSessionId = sessionId,
                activeSessionIndex = 0,
                selectedProviderId = "p_gemini_1",
                controllerProviderId = null,
                executionMode = ExecutionMode.FINAL_CLOUD.name,
                activeModelContext = "Gemini 1 (gemini-2.5-flash)"
            ).getOrThrow()

            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return KitMitViewModel(
                        repository = repo,
                        aiRouter = MultiAiRouter(modelManager),
                        currentUserId = "local",
                        sessionPersistenceRepository = persistenceRepo,
                        modelManager = modelManager
                    ) as T
                }
            }
            val reloadedVm = ViewModelProvider(store, factory)[KitMitViewModel::class.java]

            val restoredMessages = withTimeout(5_000L) {
                reloadedVm.messagesState.first {
                    it is UiState.Success && it.data.size == 2
                } as UiState.Success
            }

            assertEquals(sessionId, reloadedVm.activeSessionId.value)
            assertEquals(0, reloadedVm.activeSessionIndex.value)
            assertEquals("p_gemini_1", reloadedVm.selectedProviderId.value)
            assertEquals(ExecutionMode.FINAL_CLOUD, reloadedVm.executionMode.value)
            assertEquals("Gemini 1 (gemini-2.5-flash)", reloadedVm.activeModelContext.value)
            assertEquals("Use Room + Compose.", restoredMessages.data[1].content)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `local room repository and checkpoint store persist localImagePath for gallery photos`() = runTest {
        val fakeImagePath = "/data/user/0/com.kitmit.ai/files/chat_images/sample.jpg"
        val sessionId = repo.createSessionWithUserMessage(
            userId = "local",
            promptText = "",
            localImagePath = fakeImagePath
        ).getOrThrow()

        val msgs = repo.observeMessages("local", sessionId).first()
        assertEquals(1, msgs.size)
        assertEquals("Analyze this image.", msgs[0].content)
        assertEquals(fakeImagePath, msgs[0].localImagePath)

        val store = TaskCheckpointStore(context)
        store.clear()
        val cp = TaskCheckpoint(
            taskId = "img_task_1",
            userId = "local",
            sessionId = sessionId,
            originalPrompt = "Analyze this image.",
            executionMode = ExecutionMode.IDEA_APIS.name,
            manualProviderId = null,
            controllerProviderId = null,
            steps = emptyList(),
            currentStepIndex = 0,
            status = CheckpointStatus.PAUSED_ERROR,
            lastError = "Offline",
            localImagePath = fakeImagePath
        )
        store.save(cp)
        val restored = store.loadForUser("local")!!
        assertEquals(fakeImagePath, restored.localImagePath)
        store.clear()

        assertNull(com.example.util.ImageAttachmentHelper.decodePreviewBitmap(""))
        assertNull(com.example.util.ImageAttachmentHelper.decodePreviewBitmap("/nonexistent/path/img.jpg"))
    }

    @Test
    fun `pdf export preserves all text, indentation, language tags, and unclosed code blocks`() {
        val markdown = """
            # Architecture Overview
            Intro paragraph with **bold** and `inline`.

            ```kotlin
            fun main() {
                println("Preserved")
            }
            ```

            Closing summary line.

            ```python
            def unclosed_block():
                return 42
        """.trimIndent()

        val segments = PdfExportService.splitMarkdownForPdf(markdown)
        val codeSegments = segments.filter { it.isCode }
        assertEquals(2, codeSegments.size)
        assertEquals("kotlin", codeSegments[0].language)
        assertTrue(codeSegments[0].text.contains("    println(\"Preserved\")"))
        assertEquals("python", codeSegments[1].language)
        assertTrue(codeSegments[1].text.contains("    return 42"))

        val proseText = segments.filter { !it.isCode }.joinToString("\n") { it.text }
        assertTrue(proseText.contains("Architecture Overview"))
        assertTrue(proseText.contains("Closing summary line."))
    }

    @Test
    fun `pdf page planner paginates large text and code blocks across pages without loss`() {
        val manyLines = (1..90).joinToString("\n") { idx -> "    val item$idx = $idx * 2" }
        val messages = listOf(
            ChatMessage(id = "u1", role = "user", content = "Generate a large Kotlin module"),
            ChatMessage(
                id = "a1",
                role = "assistant",
                providerName = "Gemini 1",
                modelUsed = "gemini-2.5-flash",
                content = "Here is the complete module:\n\n```kotlin\n$manyLines\n```\n\nAll 90 items included."
            )
        )

        val pages = PdfExportService.planPdfPages(
            documentTitle = "Large Kotlin Module",
            messages = messages,
            pageWidth = PdfExportService.DEFAULT_PAGE_WIDTH,
            pageHeight = PdfExportService.DEFAULT_PAGE_HEIGHT,
            dateStr = "Nov 29, 2026"
        )

        assertTrue(pages.size >= 2)
        val allCodeLines = pages.flatMap { page ->
            page.commands.filterIsInstance<PdfExportService.PdfDrawCommand.CodeBlock>()
                .flatMap { it.lines }
        }
        assertTrue(allCodeLines.any { it.contains("val item1 = 1 * 2") })
        assertTrue(allCodeLines.any { it.contains("val item90 = 90 * 2") })
        val allTextLines = pages.flatMap { page ->
            page.commands.filterIsInstance<PdfExportService.PdfDrawCommand.TextLine>()
                .map { it.text }
        }
        assertTrue(allTextLines.any { it.contains("All 90 items included.") })
    }

    @Test
    fun `printing framework adapter lays out structured pages and printActiveChatPdf dispatches PrintManager`() {
        val emptyResult = PdfExportService.printActiveChatPdf(context, null, emptyList())
        assertTrue(emptyResult.isFailure)

        val session = ChatSession(id = "s_print", title = "Print Framework Demo")
        val codeLines = (1..75).joinToString("\n") { "    val step$it = $it" }
        val messages = listOf(
            ChatMessage(id = "m1", sessionId = "s_print", role = "user", content = "Show Hello World in Kotlin"),
            ChatMessage(
                id = "m2",
                sessionId = "s_print",
                role = "assistant",
                providerName = "KitMit Cloud AI",
                modelUsed = "gemini-3.8-flash",
                content = "Sure:\n```kotlin\n$codeLines\n```\nDone!"
            )
        )

        val adapter = PdfExportService.ChatThreadPrintDocumentAdapter(
            context = context,
            documentTitle = session.title,
            messages = messages
        )
        val attrs = android.print.PrintAttributes.Builder()
            .setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(android.print.PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS)
            .build()

        val (info, changed) = adapter.layoutDocument(attrs)
        assertTrue(changed)
        assertTrue(info.pageCount >= 2)
        assertEquals("print_framework_demo.pdf", info.name)
        assertEquals(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT, info.contentType)
        adapter.onFinish()

        val printResult = PdfExportService.printActiveChatPdf(context, session, messages)
        assertTrue(printResult.isSuccess)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `delete provider removes only target provider from viewmodel room vault and controller`() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val store = ViewModelStore()
        try {
            val dao = db.kitMitDao()
            val vault = com.example.data.ai.ProviderCredentialVault(context)
            val secureRepo = LocalRoomRepository(dao, vault)
            val manager = ModelManager(repository = secureRepo, dao = dao, credentialVault = vault)

            val p1 = manager.registerProvider(
                "local",
                ProviderConfig(
                    name = "Gemini 1",
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
                    apiKey = "secret-key-p1",
                    priority = 1L,
                    active = true
                )
            ).getOrThrow()
            val p2 = manager.registerProvider(
                "local",
                ProviderConfig(
                    name = "Groq",
                    baseUrl = "https://api.groq.com/openai/v1",
                    apiKey = "secret-key-p2",
                    priority = 2L,
                    active = true
                )
            ).getOrThrow()

            val vm = ViewModelProvider(
                store,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return KitMitViewModel(
                            repository = secureRepo,
                            aiRouter = MultiAiRouter(manager),
                            currentUserId = "local",
                            sessionPersistenceRepository = SessionPersistenceRepository(dao),
                            modelManager = manager
                        ) as T
                    }
                }
            )[KitMitViewModel::class.java]

            vm.selectProvider(p1.id)
            assertEquals(p1.id, vm.selectedProviderId.value)

            val deletedCallback = kotlinx.coroutines.CompletableDeferred<String>()
            var clearedControllerId: String? = p1.id
            vm.deleteProvider(p1.id) { deletedId ->
                if (clearedControllerId == deletedId) {
                    clearedControllerId = null
                }
                deletedCallback.complete(deletedId)
            }

            val remaining = withTimeout(5_000L) {
                deletedCallback.await()
                secureRepo.observeProviders("local").first { it.size == 1 }
            }
            assertEquals(1, remaining.size)
            assertEquals(p2.id, remaining[0].id)
            assertEquals("Groq", remaining[0].name)
            assertEquals("", vault.getKey(p1.id))
            assertEquals("secret-key-p2", vault.getKey(p2.id))
            assertNull(vm.selectedProviderId.value)
            assertNull(clearedControllerId)
            assertFalse(manager.connectionStates.value.containsKey(p1.id))
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
}
