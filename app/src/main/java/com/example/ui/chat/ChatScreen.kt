package com.example.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.ProviderHealthRecord
import com.example.data.local.TaskCheckpoint
import com.example.data.model.ChatMessage
import com.example.data.model.ChatSession
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.example.ui.components.MarkdownMessageContent
import com.example.ui.components.ModelSwitcherBottomSheet
import com.example.ui.components.UnifiedSettingsSheet
import com.example.ui.components.WebAppRunnerSheet
import com.example.ui.components.WebRunnerSource
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemeSettings
import com.example.util.ChatImageAttachment
import com.example.util.ImageAttachmentHelper
import com.example.util.PdfExportService
import com.example.viewmodel.ExecutionMode
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    isCloudSync: Boolean,
    userEmail: String?,
    providersState: UiState<List<ProviderConfig>>,
    sessionsState: UiState<List<ChatSession>>,
    messagesState: UiState<List<ChatMessage>>,
    activeSessionId: String?,
    selectedProviderId: String?,
    executionMode: ExecutionMode = ExecutionMode.IDEA_APIS,
    isFinalPromptMode: Boolean,
    themeSettings: ThemeSettings,
    isGenerating: Boolean,
    liveStepStatus: String? = null,
    pendingCheckpoint: TaskCheckpoint? = null,
    isOnline: Boolean = true,
    providerHealth: Map<String, ProviderHealthRecord> = emptyMap(),
    bannerMessage: String?,
    onDismissBanner: () -> Unit,
    onSelectProvider: (String?) -> Unit,
    onSelectExecutionMode: (ExecutionMode) -> Unit = {},
    onSetFinalPromptMode: (Boolean) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorPalette: (AppColorPalette) -> Unit,
    onToggleLowDataMode: (Boolean) -> Unit = {},
    onSelectControllerProvider: (String?) -> Unit = {},
    onSelectSession: (String?) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onSendMessage: (String, ChatImageAttachment?) -> Unit,
    onResumeCheckpoint: () -> Unit = {},
    onDiscardCheckpoint: () -> Unit = {},
    onOpenApiSettings: () -> Unit,
    onSignInClick: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var inputText by remember { mutableStateOf("") }
    var historySearchQuery by remember { mutableStateOf("") }
    var showProviderMenu by remember { mutableStateOf(false) }
    var showModelSwitcherSheet by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var pendingImageAttachment by remember { mutableStateOf<ChatImageAttachment?>(null) }
    var isPreparingImage by remember { mutableStateOf(false) }
    var activeWebRunnerSource by remember { mutableStateOf<WebRunnerSource?>(null) }
    var exportFeedback by remember { mutableStateOf<String?>(null) }
    var sessionPendingDelete by remember { mutableStateOf<ChatSession?>(null) }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isPreparingImage = true
                ImageAttachmentHelper.prepareFromUri(context, uri)
                    .onSuccess { attachment ->
                        pendingImageAttachment?.let { old ->
                            ImageAttachmentHelper.deleteImageFile(old.localPath)
                        }
                        pendingImageAttachment = attachment
                    }
                    .onFailure { err ->
                        exportFeedback = err.localizedMessage ?: "Failed to load selected gallery image"
                    }
                isPreparingImage = false
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val providers = (providersState as? UiState.Success)?.data.orEmpty()
    val sessions = (sessionsState as? UiState.Success)?.data.orEmpty()
    val filteredSessions = remember(sessions, historySearchQuery) {
        val query = historySearchQuery.trim()
        if (query.isEmpty()) {
            sessions
        } else {
            sessions.filter { session ->
                session.title.contains(query, ignoreCase = true) ||
                    session.lastMessagePreview.contains(query, ignoreCase = true) ||
                    session.lastModelUsed.contains(query, ignoreCase = true)
            }
        }
    }
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
    val activeSession = remember(sessions, activeSessionId) {
        sessions.firstOrNull { it.id == activeSessionId }
    }
    val selectedProvider = remember(providers, selectedProviderId) {
        providers.firstOrNull { it.id == selectedProviderId }
    }
    val externalIdeaProviders = remember(providers) {
        providers.filter { it.resolvedType != ProviderType.FIREBASE_AI }
    }
    val externalActiveCount = remember(externalIdeaProviders) {
        externalIdeaProviders.count { it.active }
    }
    val activeCount = remember(providers) { providers.count { it.active } }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                PdfExportService.saveChatAsPdfToUri(context, uri, activeSession, messages)
                    .onSuccess { exportFeedback = "Saved conversation as PDF on device" }
                    .onFailure { err -> exportFeedback = err.localizedMessage ?: "PDF save failed" }
            }
        }
    }

    val saveTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                PdfExportService.saveChatAsTextToUri(context, uri, activeSession, messages)
                    .onSuccess { exportFeedback = "Saved conversation as Text (.txt) on device" }
                    .onFailure { err -> exportFeedback = err.localizedMessage ?: "Text save failed" }
            }
        }
    }

    var pendingCodeDownload by remember { mutableStateOf<String?>(null) }
    val saveCodeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val codeContent = pendingCodeDownload
        pendingCodeDownload = null
        if (uri != null && !codeContent.isNullOrEmpty()) {
            scope.launch {
                PdfExportService.saveTextContentToUri(context, uri, codeContent)
                    .onSuccess { exportFeedback = "Code file saved to device" }
                    .onFailure { err -> exportFeedback = err.localizedMessage ?: "Code save failed" }
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, isGenerating) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(exportFeedback) {
        if (exportFeedback != null) {
            delay(2500)
            exportFeedback = null
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.widthIn(max = 310.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.kitmit_launcher_fg),
                            contentDescription = "KitMit AI icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("KitMit AI", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (isCloudSync && !userEmail.isNullOrBlank()) {
                                    "Cloud Sync • $userEmail"
                                } else {
                                    "Local Mode • No Login Required"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            onNewChat()
                            scope.launch { drawerState.close() }
                        },
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drawer_new_chat_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddComment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "New Chat",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Chat History",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (historySearchQuery.isNotBlank()) {
                            Text(
                                text = "${filteredSessions.size} match(es)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = historySearchQuery,
                        onValueChange = { historySearchQuery = it },
                        placeholder = { Text("Search chats by keyword…") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search chat history",
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (historySearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { historySearchQuery = "" },
                                    modifier = Modifier.testTag("clear_history_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("history_search_input")
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        when (sessionsState) {
                            is UiState.Loading -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                }
                            }

                            is UiState.Error -> {
                                Text(
                                    text = sessionsState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            is UiState.Success -> {
                                if (sessions.isEmpty()) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Forum,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "No saved chats yet",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else if (filteredSessions.isEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "No chats matching \"$historySearchQuery\"",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        TextButton(onClick = { historySearchQuery = "" }) {
                                            Text("Clear search")
                                        }
                                    }
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(filteredSessions, key = { it.id }) { session ->
                                            val isSelected = session.id == activeSessionId
                                            Surface(
                                                onClick = {
                                                    onSelectSession(session.id)
                                                    scope.launch { drawerState.close() }
                                                },
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surface
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("history_session_${session.id}")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = session.title,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (session.lastMessagePreview.isNotBlank()) {
                                                            Text(
                                                                text = session.lastMessagePreview,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        if (session.lastModelUsed.isNotBlank()) {
                                                            Text(
                                                                text = session.lastModelUsed,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    IconButton(
                                                        onClick = { sessionPendingDelete = session },
                                                        modifier = Modifier.testTag("delete_session_${session.id}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Delete chat session",
                                                            tint = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                scope.launch { drawerState.close() }
                                onOpenApiSettings()
                            },
                            modifier = Modifier.testTag("drawer_api_settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("API Settings")
                        }
                        if (isCloudSync) {
                            TextButton(
                                onClick = onSignOut,
                                modifier = Modifier.testTag("sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign out")
                            }
                        } else {
                            TextButton(
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    onSignInClick()
                                },
                                modifier = Modifier.testTag("optional_google_sync_button")
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cloud Sync")
                            }
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("open_history_drawer_button")
                        ) {
                            Icon(Icons.Rounded.Menu, contentDescription = "Open chat history")
                        }
                    },
                    title = {
                        Box {
                            Surface(
                                onClick = { showProviderMenu = true },
                                color = when (executionMode) {
                                    ExecutionMode.FINAL_CLOUD -> MaterialTheme.colorScheme.primaryContainer
                                    ExecutionMode.GUIDED_STEPS -> MaterialTheme.colorScheme.tertiaryContainer
                                    ExecutionMode.IDEA_APIS -> MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .border(
                                        1.dp,
                                        if (executionMode != ExecutionMode.IDEA_APIS) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                        },
                                        RoundedCornerShape(50)
                                    )
                                    .testTag("provider_selector_dropdown")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            executionMode == ExecutionMode.FINAL_CLOUD -> Icons.Rounded.Bolt
                                            executionMode == ExecutionMode.GUIDED_STEPS -> Icons.Rounded.Star
                                            selectedProvider == null -> Icons.Rounded.SwapHoriz
                                            else -> Icons.Rounded.AutoAwesome
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    val controllerName = providers
                                        .firstOrNull { it.id == themeSettings.controllerProviderId }?.name
                                        ?: "Auto"
                                    Text(
                                        text = when {
                                            executionMode == ExecutionMode.FINAL_CLOUD -> "Cloud AI (Final Prompt)"
                                            executionMode == ExecutionMode.GUIDED_STEPS -> "Guided ($controllerName)"
                                            selectedProvider != null -> selectedProvider.name
                                            else -> "Idea APIs ($externalActiveCount active)"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = when (executionMode) {
                                            ExecutionMode.FINAL_CLOUD -> MaterialTheme.colorScheme.onPrimaryContainer
                                            ExecutionMode.GUIDED_STEPS -> MaterialTheme.colorScheme.onTertiaryContainer
                                            ExecutionMode.IDEA_APIS -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 175.dp)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = "Choose AI provider"
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showProviderMenu,
                                onDismissRequest = { showProviderMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Guided Steps ★ (Controller AI)", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Controller plans ordered steps & picks the best model for each step",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                    },
                                    trailingIcon = {
                                        if (executionMode == ExecutionMode.GUIDED_STEPS) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        onSelectExecutionMode(ExecutionMode.GUIDED_STEPS)
                                        showProviderMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Final Prompt ⚡ Cloud AI", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Uses built-in KitMit Cloud AI only for your final prompt",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    },
                                    trailingIcon = {
                                        if (executionMode == ExecutionMode.FINAL_CLOUD) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        onSelectExecutionMode(ExecutionMode.FINAL_CLOUD)
                                        showProviderMenu = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text("Auto-Switch ($externalActiveCount Idea APIs)", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Tries all active APIs in priority order (keeps Cloud AI idle)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                                    },
                                    trailingIcon = {
                                        if (executionMode == ExecutionMode.IDEA_APIS && selectedProviderId == null) {
                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        onSelectExecutionMode(ExecutionMode.IDEA_APIS)
                                        onSelectProvider(null)
                                        showProviderMenu = false
                                    }
                                )
                                HorizontalDivider()
                                externalIdeaProviders.forEach { provider ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text("#${provider.priority} ${provider.name}")
                                                Text(
                                                    provider.modelName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        },
                                        trailingIcon = {
                                            if (executionMode == ExecutionMode.IDEA_APIS && selectedProviderId == provider.id) {
                                                Icon(Icons.Rounded.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            onSelectExecutionMode(ExecutionMode.IDEA_APIS)
                                            onSelectProvider(provider.id)
                                            showProviderMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                activeWebRunnerSource = WebRunnerSource.LiveUrl("https://example.com")
                            },
                            modifier = Modifier.testTag("open_web_runner_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = "Open in-app web & app runner"
                            )
                        }
                        IconButton(
                            onClick = { showThemeSheet = true },
                            modifier = Modifier.testTag("open_theme_customizer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "All Settings: models, theme & battery"
                            )
                        }
                        IconButton(
                            onClick = onNewChat,
                            modifier = Modifier.testTag("top_new_chat_button")
                        ) {
                            Icon(Icons.Rounded.AddComment, contentDescription = "New Chat")
                        }
                        IconButton(
                            onClick = { showExportDialog = true },
                            enabled = messages.isNotEmpty(),
                            modifier = Modifier.testTag("export_full_chat_pdf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Export chat to local text or PDF"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxSize()
                ) {
                    val activeAlert = bannerMessage ?: exportFeedback
                    if (!activeAlert.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = activeAlert,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    onDismissBanner()
                                    exportFeedback = null
                                }) {
                                    Text("OK")
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (messagesState) {
                            is UiState.Loading -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }

                            is UiState.Error -> {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = messagesState.message,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            is UiState.Success -> {
                                if (messages.isEmpty()) {
                                    ChatEmptyState(
                                        activeProviderCount = activeCount,
                                        recentSessions = sessions.take(3),
                                        onSelectSession = onSelectSession,
                                        onOpenHistory = { scope.launch { drawerState.open() } },
                                        onSelectStarterPrompt = { starter ->
                                            onSendMessage(starter, null)
                                        },
                                        onOpenApiSettings = onOpenApiSettings
                                    )
                                } else {
                                    LazyColumn(
                                        state = listState,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        items(messages, key = { it.id }) { msg ->
                                            MessageBubbleCard(
                                                message = msg,
                                                onUseAsFinalPrompt = { refinedPrompt ->
                                                    inputText = refinedPrompt
                                                    onSetFinalPromptMode(true)
                                                    exportFeedback = "Loaded into Final Prompt ⚡ Cloud AI"
                                                },
                                                onDownloadCode = { suggestedFileName, code ->
                                                    pendingCodeDownload = code
                                                    saveCodeLauncher.launch(suggestedFileName)
                                                },
                                                onRunWebApp = { title, html ->
                                                    activeWebRunnerSource = WebRunnerSource.HtmlApp(title, html)
                                                },
                                                onExportPdf = {
                                                    PdfExportService.exportSingleMessagePdf(
                                                        context = context,
                                                        message = msg,
                                                        sessionTitle = activeSession?.title ?: "KitMit AI Response"
                                                    ).onSuccess {
                                                        exportFeedback = "Response PDF ready to save/share"
                                                    }.onFailure { err ->
                                                        exportFeedback = err.localizedMessage ?: "PDF export failed"
                                                    }
                                                },
                                                onCopiedFeedback = { feedback ->
                                                    exportFeedback = feedback
                                                }
                                            )
                                        }
                                        if (isGenerating) {
                                            item {
                                                ThinkingIndicatorCard(
                                                    executionMode = executionMode,
                                                    liveStepStatus = liveStepStatus
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Interrupted Task Checkpoint Banner (survives phone shutdown / offline drop)
                    if (pendingCheckpoint != null && !isGenerating) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .testTag("checkpoint_resume_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Stopped at Step ${pendingCheckpoint.completedStepsCount + 1}/${pendingCheckpoint.totalSteps}" +
                                            if (!isOnline) " • Offline" else "",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Text(
                                        text = pendingCheckpoint.lastError ?: "Saved checkpoint ready to resume right where it stopped",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = onResumeCheckpoint,
                                    modifier = Modifier.testTag("resume_checkpoint_button")
                                ) {
                                    Text("Resume")
                                }
                                TextButton(
                                    onClick = onDiscardCheckpoint,
                                    modifier = Modifier.testTag("discard_checkpoint_button")
                                ) {
                                    Text("Drop")
                                }
                            }
                        }
                    }

                    // Bottom Prompt Composer with 3-Stage Mode Selector (Idea APIs / Guided Steps Controller / Final Cloud AI)
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (executionMode != ExecutionMode.IDEA_APIS) {
                                    Modifier.border(
                                        1.5.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val isIdea = executionMode == ExecutionMode.IDEA_APIS
                                val isGuided = executionMode == ExecutionMode.GUIDED_STEPS
                                val isFinal = executionMode == ExecutionMode.FINAL_CLOUD

                                Surface(
                                    onClick = { onSelectExecutionMode(ExecutionMode.IDEA_APIS) },
                                    color = if (isIdea) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (isIdea) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            },
                                            RoundedCornerShape(12.dp)
                                        )
                                        .testTag("mode_idea_apis_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lightbulb,
                                            contentDescription = null,
                                            tint = if (isIdea) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Idea ($externalActiveCount)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isIdea) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Surface(
                                    onClick = { onSelectExecutionMode(ExecutionMode.GUIDED_STEPS) },
                                    color = if (isGuided) {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (isGuided) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            },
                                            RoundedCornerShape(12.dp)
                                        )
                                        .testTag("mode_guided_steps_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = if (isGuided) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Guided Steps",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isGuided) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Surface(
                                    onClick = { onSelectExecutionMode(ExecutionMode.FINAL_CLOUD) },
                                    color = if (isFinal) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (isFinal) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            },
                                            RoundedCornerShape(12.dp)
                                        )
                                        .testTag("mode_final_cloud_ai_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            tint = if (isFinal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = "Final Cloud",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isFinal) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (themeSettings.lowDataMode) {
                                Surface(
                                    onClick = { showThemeSheet = true },
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.testTag("low_data_active_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Fast • Low MB & Battery Saver ON",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }

                            if (isPreparingImage || pendingImageAttachment != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pending_image_preview")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (isPreparingImage) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Text(
                                                text = "Preparing gallery image (low MB)…",
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f)
                                            )
                                        } else {
                                            val attachment = pendingImageAttachment!!
                                            val previewBitmap by produceState<Bitmap?>(null, attachment.localPath) {
                                                value = withContext(Dispatchers.IO) {
                                                    ImageAttachmentHelper.decodePreviewBitmap(attachment.localPath)
                                                }
                                            }
                                            if (previewBitmap != null) {
                                                Image(
                                                    bitmap = previewBitmap!!.asImageBitmap(),
                                                    contentDescription = "Selected gallery photo",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Gallery Photo Ready",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Compressed (${(attachment.jpegBytes.size / 1024).coerceAtLeast(1)} KB) • Tap send or add a question",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    ImageAttachmentHelper.deleteImageFile(attachment.localPath)
                                                    pendingImageAttachment = null
                                                },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("remove_pending_image_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Remove attached photo"
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val canSend = (inputText.isNotBlank() || pendingImageAttachment != null) &&
                                !isGenerating &&
                                !isPreparingImage

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    onClick = {
                                        galleryPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !isGenerating && !isPreparingImage,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("attach_gallery_image_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = "Attach photo from gallery",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    placeholder = {
                                        Text(
                                            when {
                                                pendingImageAttachment != null -> "Ask about this photo (or tap Send)…"
                                                executionMode == ExecutionMode.FINAL_CLOUD -> "Write or paste your Final Prompt for Cloud AI…"
                                                executionMode == ExecutionMode.GUIDED_STEPS -> "Goal for Controller AI (auto-picks best models step-by-step)…"
                                                else -> "Brainstorm ideas step-by-step (Gemini / ChatGPT)…"
                                            }
                                        )
                                    },
                                    maxLines = 5,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = if (isFinalPromptMode) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                        }
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            if (canSend) {
                                                val prompt = inputText
                                                val attachment = pendingImageAttachment
                                                inputText = ""
                                                pendingImageAttachment = null
                                                onSendMessage(prompt, attachment)
                                            }
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("chat_message_input")
                                )

                                Surface(
                                    onClick = {
                                        if (canSend) {
                                            val prompt = inputText
                                            val attachment = pendingImageAttachment
                                            inputText = ""
                                            pendingImageAttachment = null
                                            onSendMessage(prompt, attachment)
                                        }
                                    },
                                    enabled = canSend,
                                    color = if (canSend) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(50.dp)
                                        .testTag("send_message_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (isGenerating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(22.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                                contentDescription = "Send message",
                                                tint = if (canSend) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // Bottom Model Switcher Bar (shows Default or active model; tap to open all models & priorities)
                            val bottomModelLabel = when {
                                executionMode == ExecutionMode.FINAL_CLOUD -> "Cloud AI (Final)"
                                executionMode == ExecutionMode.GUIDED_STEPS -> {
                                    val ctrl = providers.firstOrNull { it.id == themeSettings.controllerProviderId }?.name ?: "Auto"
                                    "Guided ($ctrl)"
                                }
                                selectedProvider != null -> "#${selectedProvider.priority} ${selectedProvider.name}"
                                else -> "Default • Auto-Switch ($externalActiveCount)"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    onClick = { showModelSwitcherSheet = true },
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.38f),
                                            RoundedCornerShape(50)
                                        )
                                        .testTag("bottom_model_switcher_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = bottomModelLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 220.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Switch AI model",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                TextButton(
                                    onClick = { showThemeSheet = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("bottom_all_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "All Settings",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (activeWebRunnerSource != null) {
        WebAppRunnerSheet(
            initialSource = activeWebRunnerSource!!,
            onDismiss = { activeWebRunnerSource = null }
        )
    }

    if (showModelSwitcherSheet) {
        ModelSwitcherBottomSheet(
            providers = providers,
            providerHealth = providerHealth,
            selectedProviderId = selectedProviderId,
            controllerProviderId = themeSettings.controllerProviderId,
            executionMode = executionMode,
            onSelectDefault = {
                onSelectExecutionMode(ExecutionMode.IDEA_APIS)
                onSelectProvider(null)
            },
            onSelectFinalCloud = {
                onSelectExecutionMode(ExecutionMode.FINAL_CLOUD)
            },
            onSelectGuidedSteps = {
                onSelectExecutionMode(ExecutionMode.GUIDED_STEPS)
            },
            onSelectProvider = { chosen ->
                if (chosen.resolvedType == ProviderType.FIREBASE_AI) {
                    onSelectExecutionMode(ExecutionMode.FINAL_CLOUD)
                } else {
                    onSelectExecutionMode(ExecutionMode.IDEA_APIS)
                    onSelectProvider(chosen.id)
                }
            },
            onOpenApiSettings = onOpenApiSettings,
            onDismiss = { showModelSwitcherSheet = false }
        )
    }

    if (showThemeSheet) {
        UnifiedSettingsSheet(
            themeSettings = themeSettings,
            providers = providers,
            onSelectThemeMode = onSelectThemeMode,
            onSelectColorPalette = onSelectColorPalette,
            onToggleLowDataMode = onToggleLowDataMode,
            onSelectControllerProvider = onSelectControllerProvider,
            onOpenModelSwitcher = { showModelSwitcherSheet = true },
            onOpenApiSettings = onOpenApiSettings,
            onClearCache = {
                scope.launch {
                    val deleted = PdfExportService.cleanupExportCache(
                        context = context,
                        maxAgeMillis = 0L,
                        maxFilesToKeep = 0
                    )
                    exportFeedback = if (deleted > 0) {
                        "Cleared $deleted cached export file(s)"
                    } else {
                        "Cache is already clean (0 B)"
                    }
                }
            },
            onDismiss = { showThemeSheet = false }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Conversation") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Print or save the active chat thread with all text & code blocks preserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ExportOptionCard(
                        icon = Icons.Rounded.Print,
                        title = "Print / System PDF (Print Framework)",
                        subtitle = "Preview, print, or Save as PDF preserving all text & code blocks",
                        onClick = {
                            showExportDialog = false
                            PdfExportService.printActiveChatPdf(context, activeSession, messages)
                                .onSuccess { exportFeedback = "Opened Android Print & PDF Preview" }
                                .onFailure { err -> exportFeedback = err.localizedMessage ?: "Print PDF failed" }
                        },
                        modifier = Modifier.testTag("export_print_framework_pdf_button")
                    )
                    ExportOptionCard(
                        icon = Icons.Rounded.PictureAsPdf,
                        title = "Save PDF to Device (.pdf)",
                        subtitle = "Formatted A4 document with highlighted code blocks",
                        onClick = {
                            showExportDialog = false
                            savePdfLauncher.launch(PdfExportService.suggestedExportFileName(activeSession, "pdf"))
                        },
                        modifier = Modifier.testTag("export_save_local_pdf_button")
                    )
                    ExportOptionCard(
                        icon = Icons.Rounded.Description,
                        title = "Save Text to Device (.txt)",
                        subtitle = "Lightweight plain-text transcript",
                        onClick = {
                            showExportDialog = false
                            saveTxtLauncher.launch(PdfExportService.suggestedExportFileName(activeSession, "txt"))
                        },
                        modifier = Modifier.testTag("export_save_local_txt_button")
                    )
                    ExportOptionCard(
                        icon = Icons.Rounded.Share,
                        title = "Share as PDF",
                        subtitle = "Send PDF via messaging, Drive, or email",
                        onClick = {
                            showExportDialog = false
                            PdfExportService.exportFullSessionPdf(context, activeSession, messages)
                                .onSuccess { exportFeedback = "Chat PDF ready to share" }
                                .onFailure { err -> exportFeedback = err.localizedMessage ?: "PDF export failed" }
                        },
                        modifier = Modifier.testTag("export_share_pdf_button")
                    )
                    ExportOptionCard(
                        icon = Icons.Rounded.Share,
                        title = "Share as Text (.txt)",
                        subtitle = "Share plain-text conversation file",
                        onClick = {
                            showExportDialog = false
                            PdfExportService.shareFullSessionText(context, activeSession, messages)
                                .onSuccess { exportFeedback = "Chat text ready to share" }
                                .onFailure { err -> exportFeedback = err.localizedMessage ?: "Text export failed" }
                        },
                        modifier = Modifier.testTag("export_share_txt_button")
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (sessionPendingDelete != null) {
        AlertDialog(
            onDismissRequest = { sessionPendingDelete = null },
            title = { Text("Delete Chat?") },
            text = { Text("Delete \"${sessionPendingDelete!!.title}\" and all its messages?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSession(sessionPendingDelete!!.id)
                        sessionPendingDelete = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { sessionPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ExportOptionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                RoundedCornerShape(14.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageBubbleCard(
    message: ChatMessage,
    onUseAsFinalPrompt: (String) -> Unit,
    onDownloadCode: (suggestedFileName: String, code: String) -> Unit,
    onRunWebApp: (title: String, html: String) -> Unit,
    onExportPdf: () -> Unit,
    onCopiedFeedback: ((String) -> Unit)? = null
) {
    val isUser = message.role == "user"
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var copiedFull by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFull) {
        if (copiedFull) {
            delay(1800)
            copiedFull = false
        }
    }

    fun copyMessageText(rawText: String) {
        clipboardManager.setText(AnnotatedString(rawText))
        runCatching {
            val sysClipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            sysClipboard?.setPrimaryClip(ClipData.newPlainText("KitMit AI Message", rawText))
        }
        copiedFull = true
        onCopiedFeedback?.invoke("Copied")
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        if (isUser) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                modifier = Modifier.widthIn(max = 560.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (message.localImagePath.isNotBlank()) {
                        val userPhotoBitmap by produceState<Bitmap?>(null, message.localImagePath) {
                            value = withContext(Dispatchers.IO) {
                                ImageAttachmentHelper.decodePreviewBitmap(message.localImagePath)
                            }
                        }
                        if (userPhotoBitmap != null) {
                            Image(
                                bitmap = userPhotoBitmap!!.asImageBitmap(),
                                contentDescription = "Attached gallery photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .widthIn(max = 260.dp)
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }
                    }
                    SelectionContainer {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.testTag("user_message_text_${message.id}")
                        )
                    }
                }
            }

            DisableSelection {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    TextButton(
                        onClick = { copyMessageText(message.content) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("copy_user_message_${message.id}")
                    ) {
                        Icon(
                            imageVector = if (copiedFull) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy User Message",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (copiedFull) "Copied" else "Copy",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SelectionContainer {
                        MarkdownMessageContent(
                            markdown = message.content,
                            textColor = MaterialTheme.colorScheme.onSurface,
                            onDownloadCode = onDownloadCode,
                            onRunWebApp = onRunWebApp,
                            modifier = Modifier.testTag("ai_message_selectable_${message.id}")
                        )
                    }

                    DisableSelection {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                        // Model attribution badge + action buttons isolated from text selection
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.Center,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    val badgeLabel = listOf(message.providerName, message.modelUsed)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • ")
                                        .ifBlank { "KitMit AI" }
                                    Text(
                                        text = badgeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 185.dp)
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { onUseAsFinalPrompt(message.content) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("send_to_final_prompt_${message.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = "Load into Final Prompt Cloud AI",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "To Final AI →",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                TextButton(
                                    onClick = { copyMessageText(message.content) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("copy_full_message_${message.id}")
                                ) {
                                    Icon(
                                        imageVector = if (copiedFull) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy Full Message",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = if (copiedFull) "Copied" else "Copy",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }

                                TextButton(
                                    onClick = onExportPdf,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("export_response_pdf_${message.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = "Export response to PDF",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "PDF",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        if (message.fallbackNote.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = message.fallbackNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingIndicatorCard(
    executionMode: ExecutionMode,
    liveStepStatus: String?
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.border(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            RoundedCornerShape(16.dp)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = liveStepStatus ?: when (executionMode) {
                    ExecutionMode.FINAL_CLOUD -> "KitMit Cloud AI is executing your Final Prompt…"
                    ExecutionMode.GUIDED_STEPS -> "Controller AI is organizing step-by-step execution…"
                    ExecutionMode.IDEA_APIS -> "Brainstorming via Idea APIs (Smart Routing)…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChatEmptyState(
    activeProviderCount: Int,
    recentSessions: List<ChatSession>,
    onSelectSession: (String?) -> Unit,
    onOpenHistory: () -> Unit,
    onSelectStarterPrompt: (String) -> Unit,
    onOpenApiSettings: () -> Unit
) {
    val starters = listOf(
        "Write a clean Kotlin Coroutines + Flow retry helper with exponential backoff.",
        "Build a Python FastAPI CRUD endpoint with Pydantic validation.",
        "Design a normalized SQL schema for multi-provider API keys and chat history.",
        "Explain how HTTP 429 rate-limit fallback works in resilient AI apps."
    )

    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Spacer(Modifier.height(12.dp))
            Image(
                painter = painterResource(id = R.drawable.kitmit_launcher_fg),
                contentDescription = "KitMit AI logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Welcome to KitMit AI",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$activeProviderCount active AI provider(s) ready • 100% Free Built-in Gemini included",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }

        if (recentSessions.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Conversations",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = onOpenHistory) {
                        Text("View All")
                    }
                }
            }
            items(recentSessions, key = { "recent_${it.id}" }) { session ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSession(session.id) }
                        .testTag("empty_recent_session_${session.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (session.lastMessagePreview.isNotBlank()) {
                                Text(
                                    text = session.lastMessagePreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        items(starters) { prompt ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelectStarterPrompt(prompt) }
            ) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        item {
            TextButton(onClick = onOpenApiSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Configure unlimited Free AI APIs in Settings")
            }
        }
    }
}
