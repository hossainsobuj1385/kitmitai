package com.example

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.ModelManager
import com.example.data.ai.MultiAiRouter
import com.example.data.ai.ProviderCredentialVault
import com.example.data.firebase.configureAppCheck
import com.example.data.local.CheckpointStatus
import com.example.data.local.KitMitDatabase
import com.example.data.local.TaskCheckpointStore
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.LocalRoomRepository
import com.example.data.repository.SessionPersistenceRepository
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOutUser
import com.example.ui.chat.ChatScreen
import com.example.ui.providers.ApiSettingsScreen
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.KitMitTheme
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemePreferencesRepository
import com.example.ui.theme.ThemeSettings
import com.example.util.PdfExportService
import com.example.viewmodel.KitMitViewModel
import com.example.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class MainDestination(val label: String) {
    CHAT("Chat"),
    API_SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            AppContent()
        }
    }
}

@Composable
fun AppContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val themeRepo = remember(context) { ThemePreferencesRepository(context.applicationContext) }
    val themeSettings by themeRepo.settingsFlow.collectAsStateWithLifecycle(initialValue = ThemeSettings())
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var authNotice by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    // Silently restore an already-authorized Google session and prune stale export cache off the main thread
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            PdfExportService.cleanupExportCache(context.applicationContext)
        }
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onUnauthenticated = {},
            scope = scope
        )
    }

    val user = currentUser
    val storageKey = user?.uid ?: "local"
    val isCloudSync = user != null

    KitMitTheme(themeSettings = themeSettings) {
        key(storageKey) {
            KitMitAppShell(
                currentUserId = storageKey,
                isCloudSync = isCloudSync,
                userEmail = user?.email,
                themeSettings = themeSettings,
                onSelectThemeMode = { mode -> scope.launch { themeRepo.setThemeMode(mode) } },
                onSelectColorPalette = { palette -> scope.launch { themeRepo.setColorPalette(palette) } },
                onToggleLowDataMode = { enabled -> scope.launch { themeRepo.setLowDataMode(enabled) } },
                onSelectControllerProvider = { id -> scope.launch { themeRepo.setControllerProviderId(id) } },
                authNotice = authNotice,
                onClearAuthNotice = { authNotice = null },
                onSignInClick = {
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            authNotice = null
                            currentUser = Firebase.auth.currentUser
                        },
                        onAuthError = { msg -> authNotice = msg },
                        scope = scope,
                        onAuthCancelled = {}
                    )
                },
                onSignOut = {
                    signOutUser(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@Composable
private fun KitMitAppShell(
    currentUserId: String,
    isCloudSync: Boolean,
    userEmail: String?,
    themeSettings: ThemeSettings,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorPalette: (AppColorPalette) -> Unit,
    onToggleLowDataMode: (Boolean) -> Unit,
    onSelectControllerProvider: (String?) -> Unit,
    authNotice: String?,
    onClearAuthNotice: () -> Unit,
    onSignInClick: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: KitMitViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val dao = KitMitDatabase.getInstance(app).kitMitDao()
                val credentialVault = ProviderCredentialVault(app.applicationContext)
                val repository = if (isCloudSync) {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    FirestoreRepository(FirebaseFirestore.getInstance(databaseId))
                } else {
                    LocalRoomRepository(dao, credentialVault)
                }
                val modelManager = ModelManager(
                    repository = repository,
                    dao = dao,
                    credentialVault = credentialVault
                )
                val sessionPersistenceRepo = SessionPersistenceRepository(dao = dao)
                KitMitViewModel(
                    repository = repository,
                    aiRouter = MultiAiRouter(modelManager = modelManager),
                    currentUserId = currentUserId,
                    checkpointStore = TaskCheckpointStore(app.applicationContext),
                    sessionPersistenceRepository = sessionPersistenceRepo,
                    modelManager = modelManager
                )
            }
        }
    )

    val providersState by viewModel.providersState.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val selectedProviderId by viewModel.selectedProviderId.collectAsStateWithLifecycle()
    val executionMode by viewModel.executionMode.collectAsStateWithLifecycle()
    val isFinalPromptMode by viewModel.isFinalPromptMode.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val liveStepStatus by viewModel.liveStepStatus.collectAsStateWithLifecycle()
    val pendingCheckpoint by viewModel.pendingCheckpoint.collectAsStateWithLifecycle()
    val providerHealth by viewModel.providerHealthState.collectAsStateWithLifecycle()
    val connectionStates by viewModel.connectionStates.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var isOnline by remember { mutableStateOf(checkNetworkAvailable(context)) }
    var lastAutoResumedTaskId by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                isOnline = true
            }

            override fun onLost(network: Network) {
                val stillOnline = checkNetworkAvailable(context)
                isOnline = stillOnline
                if (!stillOnline) {
                    lastAutoResumedTaskId = null
                }
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose {
            runCatching { cm?.unregisterNetworkCallback(callback) }
        }
    }

    LaunchedEffect(isOnline) {
        if (isOnline) {
            viewModel.onNetworkRestored()
        }
    }

    // Automatically resume where work stopped after phone power-off or internet reconnection
    LaunchedEffect(pendingCheckpoint?.taskId, isOnline, providersState, isGenerating) {
        val cp = pendingCheckpoint
        if (
            cp != null &&
            isOnline &&
            !isGenerating &&
            providersState is UiState.Success &&
            lastAutoResumedTaskId != cp.taskId
        ) {
            lastAutoResumedTaskId = cp.taskId
            viewModel.resumeCheckpoint(
                isLowDataMode = themeSettings.lowDataMode,
                controllerProviderId = themeSettings.controllerProviderId
            )
        }
    }

    var currentDestination by rememberSaveable { mutableStateOf(MainDestination.CHAT) }
    val combinedBanner = authNotice ?: bannerMessage

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.navigationBars,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentDestination == MainDestination.CHAT,
                            onClick = { currentDestination = MainDestination.CHAT },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == MainDestination.CHAT) {
                                        Icons.Rounded.Forum
                                    } else {
                                        Icons.Outlined.Forum
                                    },
                                    contentDescription = "Chat"
                                )
                            },
                            label = { Text(MainDestination.CHAT.label) },
                            modifier = Modifier.testTag("nav_chat_tab")
                        )
                        NavigationBarItem(
                            selected = currentDestination == MainDestination.API_SETTINGS,
                            onClick = { currentDestination = MainDestination.API_SETTINGS },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == MainDestination.API_SETTINGS) {
                                        Icons.Rounded.Tune
                                    } else {
                                        Icons.Outlined.Tune
                                    },
                                    contentDescription = "API Settings"
                                )
                            },
                            label = { Text(MainDestination.API_SETTINGS.label) },
                            modifier = Modifier.testTag("nav_api_settings_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail {
                        NavigationRailItem(
                            selected = currentDestination == MainDestination.CHAT,
                            onClick = { currentDestination = MainDestination.CHAT },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == MainDestination.CHAT) {
                                        Icons.Rounded.Forum
                                    } else {
                                        Icons.Outlined.Forum
                                    },
                                    contentDescription = "Chat"
                                )
                            },
                            label = { Text(MainDestination.CHAT.label) }
                        )
                        NavigationRailItem(
                            selected = currentDestination == MainDestination.API_SETTINGS,
                            onClick = { currentDestination = MainDestination.API_SETTINGS },
                            icon = {
                                Icon(
                                    imageVector = if (currentDestination == MainDestination.API_SETTINGS) {
                                        Icons.Rounded.Tune
                                    } else {
                                        Icons.Outlined.Tune
                                    },
                                    contentDescription = "API Settings"
                                )
                            },
                            label = { Text(MainDestination.API_SETTINGS.label) }
                        )
                    }
                }

                when (currentDestination) {
                    MainDestination.CHAT -> {
                        ChatScreen(
                            isCloudSync = isCloudSync,
                            userEmail = userEmail,
                            providersState = providersState,
                            sessionsState = sessionsState,
                            messagesState = messagesState,
                            activeSessionId = activeSessionId,
                            selectedProviderId = selectedProviderId,
                            executionMode = executionMode,
                            isFinalPromptMode = isFinalPromptMode,
                            themeSettings = themeSettings,
                            isGenerating = isGenerating,
                            liveStepStatus = liveStepStatus,
                            pendingCheckpoint = pendingCheckpoint,
                            isOnline = isOnline,
                            providerHealth = providerHealth,
                            bannerMessage = combinedBanner,
                            onDismissBanner = {
                                onClearAuthNotice()
                                viewModel.dismissBanner()
                            },
                            onSelectProvider = viewModel::selectProvider,
                            onSelectExecutionMode = viewModel::setExecutionMode,
                            onSetFinalPromptMode = viewModel::setFinalPromptMode,
                            onSelectThemeMode = onSelectThemeMode,
                            onSelectColorPalette = onSelectColorPalette,
                            onToggleLowDataMode = onToggleLowDataMode,
                            onSelectControllerProvider = onSelectControllerProvider,
                            onSelectSession = viewModel::selectSession,
                            onNewChat = viewModel::startNewChat,
                            onDeleteSession = viewModel::deleteSession,
                            onSendMessage = { prompt, imageAttachment ->
                                viewModel.sendMessage(
                                    promptText = prompt,
                                    imageAttachment = imageAttachment,
                                    isLowDataMode = themeSettings.lowDataMode,
                                    controllerProviderId = themeSettings.controllerProviderId
                                )
                            },
                            onResumeCheckpoint = {
                                viewModel.resumeCheckpoint(
                                    isLowDataMode = themeSettings.lowDataMode,
                                    controllerProviderId = themeSettings.controllerProviderId
                                )
                            },
                            onDiscardCheckpoint = viewModel::discardCheckpoint,
                            onOpenApiSettings = { currentDestination = MainDestination.API_SETTINGS },
                            onSignInClick = onSignInClick,
                            onSignOut = onSignOut,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    MainDestination.API_SETTINGS -> {
                        ApiSettingsScreen(
                            providersState = providersState,
                            providerHealth = providerHealth,
                            connectionStates = connectionStates,
                            controllerProviderId = themeSettings.controllerProviderId,
                            onSelectControllerProvider = onSelectControllerProvider,
                            themeSettings = themeSettings,
                            onSelectThemeMode = onSelectThemeMode,
                            onSelectColorPalette = onSelectColorPalette,
                            onToggleLowDataMode = onToggleLowDataMode,
                            onClearCache = {
                                coroutineScope.launch {
                                    PdfExportService.cleanupExportCache(
                                        context = context,
                                        maxAgeMillis = 0L,
                                        maxFilesToKeep = 0
                                    )
                                }
                            },
                            bannerMessage = combinedBanner,
                            onDismissBanner = {
                                onClearAuthNotice()
                                viewModel.dismissBanner()
                            },
                            onSaveProvider = viewModel::saveProvider,
                            onTestProvider = viewModel::testProviderConnection,
                            onToggleActive = viewModel::toggleProviderActive,
                            onMoveProvider = viewModel::moveProvider,
                            onDeleteProvider = { providerId ->
                                viewModel.deleteProvider(providerId) { deletedId ->
                                    if (themeSettings.controllerProviderId == deletedId) {
                                        onSelectControllerProvider(null)
                                    }
                                }
                            },
                            onBackToChat = { currentDestination = MainDestination.CHAT },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

private fun checkNetworkAvailable(context: Context): Boolean {
    return runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
}
