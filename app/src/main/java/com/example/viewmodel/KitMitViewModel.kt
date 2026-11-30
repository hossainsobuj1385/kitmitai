package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.ConnectionTestResult
import com.example.data.ai.ModelManager
import com.example.data.ai.MultiAiRouter
import com.example.data.ai.ProviderCredentialVault
import com.example.data.ai.ProviderHealthRecord
import com.example.data.local.CheckpointStatus
import com.example.data.local.PlannedStep
import com.example.data.local.TaskCheckpoint
import com.example.data.local.TaskCheckpointStore
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderConnectionState
import com.example.data.repository.KitMitRepository
import com.example.data.repository.SessionPersistenceRepository
import com.example.util.ChatImageAttachment
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class ExecutionMode {
    IDEA_APIS,
    GUIDED_STEPS,
    FINAL_CLOUD
}

@OptIn(ExperimentalCoroutinesApi::class)
class KitMitViewModel(
    private val repository: KitMitRepository,
    private val aiRouter: MultiAiRouter,
    private val currentUserId: String,
    private val checkpointStore: TaskCheckpointStore? = null,
    private val sessionPersistenceRepository: SessionPersistenceRepository? = null,
    private val modelManager: ModelManager? = null
) : ViewModel() {

    val providersState: StateFlow<UiState<List<ProviderConfig>>> = repository.observeProviders(currentUserId)
        .map<List<ProviderConfig>, UiState<List<ProviderConfig>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing providers", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load AI providers"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val sessionsState: StateFlow<UiState<List<ChatSession>>> = repository.observeSessions(currentUserId)
        .map<List<ChatSession>, UiState<List<ChatSession>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing sessions", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load chat sessions"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = _activeSessionId
        .flatMapLatest { sessionId ->
            if (sessionId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(currentUserId, sessionId)
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load messages"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Success(emptyList())
        )

    // Null = Auto-Switch (Smart) across active providers in priority order
    private val _selectedProviderId = MutableStateFlow<String?>(null)
    val selectedProviderId: StateFlow<String?> = _selectedProviderId.asStateFlow()

    private val _executionMode = MutableStateFlow(ExecutionMode.IDEA_APIS)
    val executionMode: StateFlow<ExecutionMode> = _executionMode.asStateFlow()

    val isFinalPromptMode: StateFlow<Boolean> = _executionMode
        .map { it == ExecutionMode.FINAL_CLOUD }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = false
        )

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _liveStepStatus = MutableStateFlow<String?>(null)
    val liveStepStatus: StateFlow<String?> = _liveStepStatus.asStateFlow()

    private val _pendingCheckpoint = MutableStateFlow<TaskCheckpoint?>(null)
    val pendingCheckpoint: StateFlow<TaskCheckpoint?> = _pendingCheckpoint.asStateFlow()

    private val _activeSessionIndex = MutableStateFlow(-1)
    val activeSessionIndex: StateFlow<Int> = _activeSessionIndex.asStateFlow()

    private val _activeModelContext = MutableStateFlow("")
    val activeModelContext: StateFlow<String> = _activeModelContext.asStateFlow()

    val providerHealthState: StateFlow<Map<String, ProviderHealthRecord>> =
        modelManager?.healthState ?: MutableStateFlow<Map<String, ProviderHealthRecord>>(emptyMap()).asStateFlow()

    val connectionStates: StateFlow<Map<String, ProviderConnectionState>> =
        modelManager?.connectionStates ?: MutableStateFlow<Map<String, ProviderConnectionState>>(emptyMap()).asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    @Volatile private var hasUserSelectedSession = false
    @Volatile private var hasUserSelectedProvider = false
    @Volatile private var hasUserChangedExecutionMode = false

    init {
        viewModelScope.launch {
            modelManager?.loadPersistedHealth()
            repository.seedDefaultFreeProviderIfEmpty(currentUserId)

            val savedContext = sessionPersistenceRepository?.loadPersistedContext(currentUserId)
            val savedCheckpoint = checkpointStore?.loadForUser(currentUserId)

            if (savedContext != null) {
                if (!hasUserSelectedProvider) {
                    _selectedProviderId.value = savedContext.selectedProviderId
                    _activeModelContext.value = savedContext.activeModelContext
                }
                if (!hasUserChangedExecutionMode) {
                    _executionMode.value = ExecutionMode.entries
                        .firstOrNull { it.name == savedContext.executionMode }
                        ?: ExecutionMode.IDEA_APIS
                }
                if (!hasUserSelectedSession) {
                    _activeSessionIndex.value = savedContext.activeSessionIndex
                    if (_activeSessionId.value.isNullOrBlank() && !savedContext.activeSessionId.isNullOrBlank()) {
                        _activeSessionId.value = savedContext.activeSessionId
                    }
                }
            }

            if (savedCheckpoint != null) {
                _pendingCheckpoint.value = savedCheckpoint
                if (!hasUserSelectedSession && savedCheckpoint.sessionId.isNotBlank()) {
                    _activeSessionId.value = savedCheckpoint.sessionId
                }
            }

            // Reconcile restored session ID against loaded Room/Firestore sessions using active index fallback
            if (savedContext != null && savedCheckpoint == null && !hasUserSelectedSession) {
                val loadedSessions = sessionsState
                    .filterIsInstance<UiState.Success<List<ChatSession>>>()
                    .first()
                    .data
                val resolvedId = SessionPersistenceRepository.resolveRestoredSessionId(loadedSessions, savedContext)
                if (resolvedId != null && !hasUserSelectedSession) {
                    _activeSessionId.value = resolvedId
                    _activeSessionIndex.value = loadedSessions.indexOfFirst { it.id == resolvedId }
                }
            }
        }
    }

    fun selectSession(sessionId: String?) {
        hasUserSelectedSession = true
        _activeSessionId.value = sessionId
        val sessions = (sessionsState.value as? UiState.Success)?.data.orEmpty()
        val index = if (sessionId.isNullOrBlank()) -1 else sessions.indexOfFirst { it.id == sessionId }
        _activeSessionIndex.value = index
        persistActiveSessionIndex(sessionId, index)
    }

    fun startNewChat() {
        hasUserSelectedSession = true
        _activeSessionId.value = null
        _activeSessionIndex.value = -1
        _bannerMessage.value = null
        persistActiveSessionIndex(null, -1)
    }

    fun selectProvider(providerId: String?) {
        hasUserSelectedProvider = true
        _selectedProviderId.value = providerId
        val providers = (providersState.value as? UiState.Success)?.data.orEmpty()
        val chosen = providers.firstOrNull { it.id == providerId }
        val contextSummary = chosen?.let { "${it.name} (${it.modelName})" } ?: "Smart Auto-Switch"
        _activeModelContext.value = contextSummary
        persistModelContext(activeModelContext = contextSummary)
    }

    fun setExecutionMode(mode: ExecutionMode) {
        hasUserChangedExecutionMode = true
        _executionMode.value = mode
        persistModelContext()
    }

    fun setFinalPromptMode(enabled: Boolean) {
        setExecutionMode(if (enabled) ExecutionMode.FINAL_CLOUD else ExecutionMode.IDEA_APIS)
    }

    fun onNetworkRestored() {
        viewModelScope.launch {
            modelManager?.onConnectivityRestored()
        }
    }

    fun dismissBanner() {
        _bannerMessage.value = null
    }

    private fun persistActiveSessionIndex(sessionId: String?, index: Int) {
        val repo = sessionPersistenceRepository ?: return
        viewModelScope.launch {
            repo.saveActiveSessionSelection(
                userId = currentUserId,
                sessionId = sessionId,
                chatIndex = index
            )
        }
    }

    private fun persistModelContext(
        controllerProviderId: String? = null,
        activeModelContext: String = _activeModelContext.value
    ) {
        val repo = sessionPersistenceRepository ?: return
        viewModelScope.launch {
            repo.saveModelContext(
                userId = currentUserId,
                selectedProviderId = _selectedProviderId.value,
                controllerProviderId = controllerProviderId,
                executionMode = _executionMode.value.name,
                activeModelContext = activeModelContext
            )
        }
    }

    fun discardCheckpoint() {
        viewModelScope.launch {
            checkpointStore?.clear()
            _pendingCheckpoint.value = null
            _liveStepStatus.value = null
        }
    }

    fun sendMessage(
        promptText: String,
        imageAttachment: ChatImageAttachment? = null,
        isLowDataMode: Boolean = false,
        controllerProviderId: String? = null
    ) {
        val trimmed = promptText.trim()
        if ((trimmed.isEmpty() && imageAttachment == null) || _isGenerating.value) return
        val effectivePrompt = trimmed.ifEmpty { "Analyze this image and help me with it." }
        val localImagePath = imageAttachment?.localPath.orEmpty()

        val providers = (providersState.value as? UiState.Success)?.data.orEmpty()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val existingSessionId = _activeSessionId.value
        val activeMode = _executionMode.value

        viewModelScope.launch {
            _isGenerating.value = true
            _bannerMessage.value = null
            _liveStepStatus.value = null
            try {
                val targetSessionId = if (existingSessionId.isNullOrBlank()) {
                    val created = repository.createSessionWithUserMessage(
                        userId = currentUserId,
                        promptText = effectivePrompt,
                        localImagePath = localImagePath
                    )
                    created.getOrElse { err ->
                        _bannerMessage.value = err.localizedMessage ?: "Failed to save chat session."
                        return@launch
                    }.also { newId ->
                        _activeSessionId.value = newId
                        _activeSessionIndex.value = 0
                        sessionPersistenceRepository?.saveActiveChatContext(
                            userId = currentUserId,
                            activeSessionId = newId,
                            activeSessionIndex = 0,
                            selectedProviderId = _selectedProviderId.value,
                            controllerProviderId = controllerProviderId,
                            executionMode = activeMode.name,
                            activeModelContext = _activeModelContext.value
                        )
                    }
                } else {
                    repository.appendMessageToSession(
                        userId = currentUserId,
                        sessionId = existingSessionId,
                        role = "user",
                        content = effectivePrompt,
                        localImagePath = localImagePath
                    ).onFailure { err ->
                        _bannerMessage.value = err.localizedMessage ?: "Failed to send message."
                        return@launch
                    }
                    val sessions = (sessionsState.value as? UiState.Success)?.data.orEmpty()
                    val currentIndex = sessions.indexOfFirst { it.id == existingSessionId }.coerceAtLeast(0)
                    _activeSessionIndex.value = currentIndex
                    sessionPersistenceRepository?.saveActiveChatContext(
                        userId = currentUserId,
                        activeSessionId = existingSessionId,
                        activeSessionIndex = currentIndex,
                        selectedProviderId = _selectedProviderId.value,
                        controllerProviderId = controllerProviderId,
                        executionMode = activeMode.name,
                        activeModelContext = _activeModelContext.value
                    )
                    existingSessionId
                }

                val initialCheckpoint = TaskCheckpoint(
                    taskId = UUID.randomUUID().toString(),
                    userId = currentUserId,
                    sessionId = targetSessionId,
                    originalPrompt = effectivePrompt,
                    executionMode = activeMode.name,
                    manualProviderId = _selectedProviderId.value,
                    controllerProviderId = controllerProviderId,
                    steps = if (activeMode == ExecutionMode.GUIDED_STEPS) {
                        emptyList()
                    } else {
                        listOf(
                            PlannedStep(
                                index = 0,
                                title = "Direct Reply",
                                instruction = effectivePrompt,
                                providerId = _selectedProviderId.value ?: "",
                                providerName = ""
                            )
                        )
                    },
                    currentStepIndex = 0,
                    status = CheckpointStatus.RUNNING,
                    localImagePath = localImagePath.ifBlank { null }
                )
                saveCheckpoint(initialCheckpoint)

                if (activeMode == ExecutionMode.GUIDED_STEPS) {
                    _liveStepStatus.value = "Controller AI is planning steps & picking best models…"
                    val (controllerName, plannedSteps) = aiRouter.planGuidedSteps(
                        prompt = effectivePrompt,
                        history = historySnapshot,
                        providers = providers,
                        controllerProviderId = controllerProviderId,
                        isLowDataMode = isLowDataMode
                    )
                    val plannedCheckpoint = initialCheckpoint.copy(
                        steps = plannedSteps,
                        currentStepIndex = 0,
                        status = CheckpointStatus.RUNNING,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    saveCheckpoint(plannedCheckpoint)
                    runGuidedCheckpointLoop(
                        checkpoint = plannedCheckpoint,
                        controllerName = controllerName,
                        providers = providers,
                        isLowDataMode = isLowDataMode,
                        imageBytes = imageAttachment?.jpegBytes,
                        imageMimeType = imageAttachment?.mimeType ?: "image/jpeg"
                    )
                } else {
                    runSingleTurnCheckpoint(
                        checkpoint = initialCheckpoint,
                        historySnapshot = historySnapshot,
                        providers = providers,
                        isLowDataMode = isLowDataMode,
                        imageBytes = imageAttachment?.jpegBytes,
                        imageMimeType = imageAttachment?.mimeType ?: "image/jpeg"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isGenerating.value = false
                _liveStepStatus.value = null
            }
        }
    }

    fun resumeCheckpoint(
        isLowDataMode: Boolean = false,
        controllerProviderId: String? = null
    ) {
        val cp = _pendingCheckpoint.value ?: return
        if (_isGenerating.value) return

        val providers = (providersState.value as? UiState.Success)?.data.orEmpty()
        val historySnapshot = (messagesState.value as? UiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _isGenerating.value = true
            _bannerMessage.value = null
            if (cp.sessionId.isNotBlank()) {
                _activeSessionId.value = cp.sessionId
            }
            try {
                val activeCp = cp.copy(
                    status = CheckpointStatus.RUNNING,
                    lastError = null,
                    controllerProviderId = controllerProviderId ?: cp.controllerProviderId,
                    updatedAtMillis = System.currentTimeMillis()
                )
                saveCheckpoint(activeCp)

                val resumedImageBytes = loadImageBytesIfExists(activeCp.localImagePath)
                if (activeCp.executionMode == ExecutionMode.GUIDED_STEPS.name) {
                    val readyCp = if (activeCp.steps.isEmpty()) {
                        _liveStepStatus.value = "Controller AI is resuming & planning steps…"
                        val (_, planned) = aiRouter.planGuidedSteps(
                            prompt = activeCp.originalPrompt,
                            history = historySnapshot,
                            providers = providers,
                            controllerProviderId = activeCp.controllerProviderId,
                            isLowDataMode = isLowDataMode
                        )
                        activeCp.copy(steps = planned).also { saveCheckpoint(it) }
                    } else {
                        activeCp
                    }
                    val controllerName = providers
                        .firstOrNull { it.id == readyCp.controllerProviderId }?.name
                        ?: "Controller AI"
                    runGuidedCheckpointLoop(
                        checkpoint = readyCp,
                        controllerName = controllerName,
                        providers = providers,
                        isLowDataMode = isLowDataMode,
                        imageBytes = resumedImageBytes
                    )
                } else {
                    runSingleTurnCheckpoint(
                        checkpoint = activeCp,
                        historySnapshot = historySnapshot,
                        providers = providers,
                        isLowDataMode = isLowDataMode,
                        imageBytes = resumedImageBytes
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isGenerating.value = false
                _liveStepStatus.value = null
            }
        }
    }

    private suspend fun loadImageBytesIfExists(localPath: String?): ByteArray? {
        if (localPath.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val file = File(localPath)
                if (file.exists()) file.readBytes() else null
            }.getOrNull()
        }
    }

    private suspend fun runSingleTurnCheckpoint(
        checkpoint: TaskCheckpoint,
        historySnapshot: List<ChatMessage>,
        providers: List<ProviderConfig>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ) {
        val isFinal = checkpoint.executionMode == ExecutionMode.FINAL_CLOUD.name
        val aiResult = aiRouter.generateReply(
            prompt = checkpoint.originalPrompt,
            history = historySnapshot,
            providers = providers,
            manualProviderId = checkpoint.manualProviderId,
            isFinalPromptMode = isFinal,
            isLowDataMode = isLowDataMode,
            imageBytes = imageBytes,
            imageMimeType = imageMimeType
        )

        aiResult.onSuccess { reply ->
            val modelSummary = "${reply.providerName} (${reply.modelUsed})"
            _activeModelContext.value = modelSummary
            sessionPersistenceRepository?.saveModelContext(
                userId = currentUserId,
                selectedProviderId = _selectedProviderId.value,
                controllerProviderId = checkpoint.controllerProviderId,
                executionMode = checkpoint.executionMode,
                activeModelContext = modelSummary
            )
            // Persist discovered model if provider was saved with "auto"
            val usedProvider = providers.firstOrNull { it.name == reply.providerName }
            if (usedProvider != null &&
                (usedProvider.modelName.isBlank() || usedProvider.modelName.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true)) &&
                reply.modelUsed.isNotBlank()
            ) {
                repository.saveProvider(currentUserId, usedProvider.copy(modelName = reply.modelUsed))
            }
            repository.appendMessageToSession(
                userId = currentUserId,
                sessionId = checkpoint.sessionId,
                role = "assistant",
                content = reply.content,
                providerName = reply.providerName,
                modelUsed = reply.modelUsed,
                fallbackNote = reply.fallbackNote
            ).onSuccess {
                clearCheckpoint()
            }.onFailure { err ->
                saveCheckpoint(
                    checkpoint.copy(
                        status = CheckpointStatus.PAUSED_ERROR,
                        lastError = ProviderCredentialVault.redactSecrets(err.localizedMessage ?: "Failed to save AI reply."),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                _bannerMessage.value = ProviderCredentialVault.redactSecrets(err.localizedMessage ?: "Failed to save AI reply.")
            }
        }.onFailure { err ->
            val msg = ProviderCredentialVault.redactSecrets(
                err.message ?: "Connection interrupted. Saved checkpoint to resume."
            )
            saveCheckpoint(
                checkpoint.copy(
                    status = CheckpointStatus.PAUSED_ERROR,
                    lastError = msg.take(200),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            _bannerMessage.value = msg
        }
    }

    private suspend fun runGuidedCheckpointLoop(
        checkpoint: TaskCheckpoint,
        controllerName: String,
        providers: List<ProviderConfig>,
        isLowDataMode: Boolean,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ) {
        var workingCp = checkpoint
        val steps = workingCp.steps.toMutableList()
        val startIndex = workingCp.currentStepIndex.coerceIn(0, steps.size)

        for (idx in startIndex until steps.size) {
            val step = steps[idx]
            _liveStepStatus.value = "Step ${idx + 1}/${steps.size}: ${step.title} (${step.providerName})"

            val priorSummary = steps.take(idx)
                .filter { !it.completedOutput.isNullOrBlank() }
                .joinToString("\n\n") { done ->
                    "[Step ${done.index + 1}: ${done.title}]\n${done.completedOutput!!.take(if (isLowDataMode) 450 else 900)}"
                }

            val stepResult = aiRouter.executeGuidedStep(
                step = step,
                totalSteps = steps.size,
                priorStepsSummary = priorSummary,
                originalPrompt = workingCp.originalPrompt,
                providers = providers,
                isLowDataMode = isLowDataMode,
                imageBytes = if (idx == 0) imageBytes else null,
                imageMimeType = imageMimeType
            )

            val reply = stepResult.getOrElse { err ->
                val pauseMsg = err.message ?: "Interrupted at Step ${idx + 1}. Tap Resume when online."
                saveCheckpoint(
                    workingCp.copy(
                        steps = steps.toList(),
                        currentStepIndex = idx,
                        status = CheckpointStatus.PAUSED_ERROR,
                        lastError = pauseMsg.take(200),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                _bannerMessage.value = pauseMsg
                return
            }

            val formattedContent = buildString {
                appendLine("### Step ${idx + 1}/${steps.size}: ${step.title}")
                appendLine()
                append(reply.content)
            }

            repository.appendMessageToSession(
                userId = currentUserId,
                sessionId = workingCp.sessionId,
                role = "assistant",
                content = formattedContent,
                providerName = reply.providerName,
                modelUsed = reply.modelUsed,
                fallbackNote = "${reply.fallbackNote} • Controlled by $controllerName".take(280)
            ).onFailure { err ->
                saveCheckpoint(
                    workingCp.copy(
                        steps = steps.toList(),
                        currentStepIndex = idx,
                        status = CheckpointStatus.PAUSED_ERROR,
                        lastError = err.localizedMessage ?: "Failed to save step ${idx + 1}.",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                _bannerMessage.value = err.localizedMessage ?: "Failed to save step ${idx + 1}."
                return
            }

            val stepModelSummary = "${reply.providerName} (${reply.modelUsed}) • Step ${idx + 1}/${steps.size}"
            _activeModelContext.value = stepModelSummary
            sessionPersistenceRepository?.saveModelContext(
                userId = currentUserId,
                selectedProviderId = _selectedProviderId.value,
                controllerProviderId = workingCp.controllerProviderId,
                executionMode = workingCp.executionMode,
                activeModelContext = stepModelSummary
            )

            steps[idx] = step.copy(completedOutput = reply.content)
            workingCp = workingCp.copy(
                steps = steps.toList(),
                currentStepIndex = idx + 1,
                status = CheckpointStatus.RUNNING,
                lastError = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            saveCheckpoint(workingCp)
        }

        clearCheckpoint()
    }

    private suspend fun saveCheckpoint(cp: TaskCheckpoint) {
        _pendingCheckpoint.value = cp
        checkpointStore?.save(cp)
    }

    private suspend fun clearCheckpoint() {
        _pendingCheckpoint.value = null
        checkpointStore?.clear()
    }

    fun testProviderConnection(
        provider: ProviderConfig,
        onResult: ((ConnectionTestResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = aiRouter.testProviderConnection(provider)
            if (result.success &&
                provider.id.isNotBlank() &&
                result.selectedModel.isNotBlank() &&
                (provider.modelName.isBlank() || provider.modelName.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true))
            ) {
                repository.saveProvider(currentUserId, provider.copy(modelName = result.selectedModel))
            }
            if (onResult != null) {
                onResult(result)
            } else {
                _bannerMessage.value = result.message
            }
        }
    }

    fun saveProvider(provider: ProviderConfig, onDone: () -> Unit) {
        viewModelScope.launch {
            val existing = (providersState.value as? UiState.Success)?.data.orEmpty()
            val res = if (modelManager != null) {
                modelManager.registerProvider(currentUserId, provider, existing).map { Unit }
            } else {
                repository.saveProvider(currentUserId, provider)
            }
            res.onSuccess {
                _bannerMessage.value = if (provider.id.isBlank()) "AI provider added." else "AI provider updated."
                onDone()
            }.onFailure { err ->
                _bannerMessage.value = ProviderCredentialVault.redactSecrets(
                    err.localizedMessage ?: "Could not save provider."
                )
            }
        }
    }

    fun toggleProviderActive(providerId: String, active: Boolean) {
        viewModelScope.launch {
            val res = modelManager?.toggleProviderActive(currentUserId, providerId, active)
                ?: repository.toggleProviderActive(currentUserId, providerId, active)
            res.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Could not update provider status."
            }
        }
    }

    fun moveProvider(providers: List<ProviderConfig>, index: Int, direction: Int) {
        val targetIndex = index + direction
        if (index !in providers.indices || targetIndex !in providers.indices) return
        val first = providers[index]
        val second = providers[targetIndex]
        viewModelScope.launch {
            val res = modelManager?.reorderProvider(currentUserId, providers, index, direction)
                ?: repository.swapProviderPriorities(currentUserId, first, second)
            res.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to reorder providers."
            }
        }
    }

    fun deleteProvider(
        providerId: String,
        onDeleted: ((String) -> Unit)? = null
    ) {
        hasUserSelectedProvider = true
        viewModelScope.launch {
            if (_selectedProviderId.value == providerId) {
                _selectedProviderId.value = null
                _activeModelContext.value = "Smart Auto-Switch"
                persistModelContext(activeModelContext = "Smart Auto-Switch")
            }
            if (_pendingCheckpoint.value?.manualProviderId == providerId) {
                clearCheckpoint()
            }
            val res = modelManager?.unregisterProvider(currentUserId, providerId)
                ?: repository.deleteProvider(currentUserId, providerId)
            res.onSuccess {
                onDeleted?.invoke(providerId)
                _bannerMessage.value = "Provider deleted and removed from Auto-Switch."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to delete provider."
            }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                _activeSessionId.value = null
                _activeSessionIndex.value = -1
                persistActiveSessionIndex(null, -1)
            }
            if (_pendingCheckpoint.value?.sessionId == sessionId) {
                clearCheckpoint()
            }
            repository.deleteSession(currentUserId, sessionId)
                .onSuccess { _bannerMessage.value = "Chat deleted." }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to delete chat."
                }
        }
    }

    companion object {
        private const val TAG = "KitMitViewModel"
    }
}
