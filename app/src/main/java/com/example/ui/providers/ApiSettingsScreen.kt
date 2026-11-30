package com.example.ui.providers

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.ApiCompatibilityEngine
import com.example.data.ai.ConnectionTestResult
import com.example.data.ai.ModelManager
import com.example.data.ai.ProviderCredentialVault
import com.example.data.ai.ProviderHealthRecord
import com.example.data.model.ConnectionStatus
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderConnectionState
import com.example.data.model.ProviderType
import com.example.ui.components.UnifiedSettingsSheet
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.ThemeSettings
import com.example.viewmodel.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiSettingsScreen(
    providersState: UiState<List<ProviderConfig>>,
    providerHealth: Map<String, ProviderHealthRecord> = emptyMap(),
    connectionStates: Map<String, ProviderConnectionState> = emptyMap(),
    controllerProviderId: String? = null,
    onSelectControllerProvider: (String?) -> Unit = {},
    themeSettings: ThemeSettings = ThemeSettings(),
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    onToggleLowDataMode: (Boolean) -> Unit = {},
    onClearCache: () -> Unit = {},
    bannerMessage: String?,
    onDismissBanner: () -> Unit,
    onSaveProvider: (ProviderConfig, () -> Unit) -> Unit,
    onTestProvider: (ProviderConfig, (ConnectionTestResult) -> Unit) -> Unit = { candidate, cb ->
        cb(
            ConnectionTestResult(
                success = false,
                protocol = ApiCompatibilityEngine.detectProtocol(candidate),
                message = "Connection test handler unavailable."
            )
        )
    },
    onToggleActive: (String, Boolean) -> Unit,
    onMoveProvider: (List<ProviderConfig>, Int, Int) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onBackToChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onBackToChat()
    }

    var editingProvider by remember { mutableStateOf<ProviderConfig?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var providerPendingDelete by remember { mutableStateOf<ProviderConfig?>(null) }
    var showFreeGuide by remember { mutableStateOf(false) }
    var showThemeAndAppSheet by remember { mutableStateOf(false) }

    val providers = (providersState as? UiState.Success)?.data.orEmpty()
    val controllerProvider = remember(providers, controllerProviderId) {
        providers.firstOrNull { it.id == controllerProviderId }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Settings & AI Models",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "${providers.size} AI Providers • ${themeSettings.mode.label} • ${themeSettings.palette.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("provider_count_subtitle")
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showThemeAndAppSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_tab_theme_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Theme, Palette & Battery Settings",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            text = "AUTO-CONTROL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    val nextPriority = ((providers.maxOfOrNull { it.priority } ?: 0L) + 1L).coerceIn(1L, 1000L)
                    editingProvider = ProviderConfig(
                        priority = nextPriority,
                        active = true,
                        providerType = ProviderType.OPENAI_COMPATIBLE.name
                    )
                    showEditorSheet = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_provider_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add AI Provider")
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
            ) {
                if (!bannerMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = ProviderCredentialVault.redactSecrets(bannerMessage),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissBanner) {
                                Text("OK")
                            }
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(16.dp)
                        )
                        .clickable { showFreeGuide = !showFreeGuide }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "How to Use 100% Free Forever",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = if (showFreeGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle free guide"
                            )
                        }
                        AnimatedVisibility(visible = showFreeGuide) {
                            Column(
                                modifier = Modifier.padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "• Simple 3-Field Setup: Enter AI Provider Name, API Endpoint / Base URL, and API Key. Models and protocol adapters are auto-detected.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "• Multi-Account Quota Rotation: Add Gemini or other providers using separate API keys so when one hits its rate limit or fails, Auto-Switch moves to the next.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "• Controller AI (Guided Steps): Tap Set Controller on any provider below to make it plan ordered steps and pick models.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Controller AI Status Card
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("controller_ai_summary_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Controller AI: ${controllerProvider?.name ?: "Auto (Priority #1 / Cloud AI)"}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Plans ordered steps & assigns the best model for each step",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (controllerProvider != null) {
                            TextButton(
                                onClick = { onSelectControllerProvider(null) },
                                modifier = Modifier.testTag("reset_controller_auto_button")
                            ) {
                                Text("Auto")
                            }
                        }
                    }
                }

                // Theme, Color Palette & Battery Saver Setup Card
                Surface(
                    onClick = { showThemeAndAppSheet = true },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            RoundedCornerShape(14.dp)
                        )
                        .testTag("settings_theme_customization_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Theme, Palette & Performance",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${themeSettings.mode.label} • ${themeSettings.palette.label}" +
                                        if (themeSettings.lowDataMode) " • Low Data ON" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        TextButton(onClick = { showThemeAndAppSheet = true }) {
                            Text("Customize")
                        }
                    }
                }

                when (providersState) {
                    is UiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    is UiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ProviderCredentialVault.redactSecrets(providersState.message),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    is UiState.Success -> {
                        if (providers.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(48.dp)
                                    )
                                    Text(
                                        text = "No AI providers configured yet",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Tap + to add Gemini or any AI endpoint with just Name, URL, and API Key.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(providers, key = { _, p -> p.id }) { index, provider ->
                                    val isController = controllerProviderId == provider.id
                                    ProviderConfigCard(
                                        provider = provider,
                                        health = providerHealth[provider.id],
                                        connectionState = connectionStates[provider.id],
                                        isController = isController,
                                        canMoveUp = index > 0,
                                        canMoveDown = index < providers.lastIndex,
                                        onToggleController = {
                                            onSelectControllerProvider(if (isController) null else provider.id)
                                        },
                                        onToggleActive = { active ->
                                            onToggleActive(provider.id, active)
                                        },
                                        onTestConnection = {
                                            onTestProvider(provider) { }
                                        },
                                        onMoveUp = { onMoveProvider(providers, index, -1) },
                                        onMoveDown = { onMoveProvider(providers, index, 1) },
                                        onEdit = {
                                            editingProvider = provider
                                            showEditorSheet = true
                                        },
                                        onDelete = { providerPendingDelete = provider }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditorSheet && editingProvider != null) {
        ProviderConfigEditorSheet(
            initial = editingProvider!!,
            onDismiss = { showEditorSheet = false },
            onTestConnection = onTestProvider,
            onSave = { updated ->
                onSaveProvider(updated) {
                    showEditorSheet = false
                }
            }
        )
    }

    if (providerPendingDelete != null) {
        AlertDialog(
            onDismissRequest = { providerPendingDelete = null },
            title = { Text("Delete AI Provider?") },
            text = {
                Text(
                    "Delete \"${providerPendingDelete!!.name}\"? It will be permanently removed from Auto-Switch while keeping all your other providers and settings intact."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProvider(providerPendingDelete!!.id)
                        providerPendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text("Confirm", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { providerPendingDelete = null },
                    modifier = Modifier.testTag("confirm_delete_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showThemeAndAppSheet) {
        UnifiedSettingsSheet(
            themeSettings = themeSettings,
            providers = providers,
            onSelectThemeMode = onSelectThemeMode,
            onSelectColorPalette = onSelectColorPalette,
            onToggleLowDataMode = onToggleLowDataMode,
            onSelectControllerProvider = onSelectControllerProvider,
            onOpenModelSwitcher = null,
            onOpenApiSettings = null,
            onClearCache = onClearCache,
            onDismiss = { showThemeAndAppSheet = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderConfigCard(
    provider: ProviderConfig,
    health: ProviderHealthRecord?,
    connectionState: ProviderConnectionState?,
    isController: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleController: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onTestConnection: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var revealKey by remember(provider.id) { mutableStateOf(false) }

    val effectiveModel = when {
        connectionState?.activeModel?.isNotBlank() == true -> connectionState.activeModel
        provider.modelName.isNotBlank() &&
            !provider.modelName.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true) -> provider.modelName
        else -> "Auto-detected on connect"
    }

    val statusText = when {
        connectionState?.status == ConnectionStatus.TESTING -> ConnectionStatus.TESTING.label
        connectionState?.status == ConnectionStatus.CONNECTED -> ConnectionStatus.CONNECTED.label
        connectionState?.status == ConnectionStatus.FAILED -> ConnectionStatus.FAILED.label
        health?.networkInterrupted == true -> "Offline"
        health != null && health.isCoolingDown() -> "Cooldown (${health.consecutiveFailures}x)"
        else -> ConnectionStatus.UNTESTED.label
    }

    val statusContainerColor = when {
        connectionState?.status == ConnectionStatus.CONNECTED -> MaterialTheme.colorScheme.primaryContainer
        connectionState?.status == ConnectionStatus.TESTING -> MaterialTheme.colorScheme.secondaryContainer
        connectionState?.status == ConnectionStatus.FAILED ||
            health?.networkInterrupted == true ||
            (health != null && health.isCoolingDown()) -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val statusTextColor = when {
        connectionState?.status == ConnectionStatus.CONNECTED -> MaterialTheme.colorScheme.onPrimaryContainer
        connectionState?.status == ConnectionStatus.TESTING -> MaterialTheme.colorScheme.onSecondaryContainer
        connectionState?.status == ConnectionStatus.FAILED ||
            health?.networkInterrupted == true ||
            (health != null && health.isCoolingDown()) -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (provider.active) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(18.dp)
            )
            .testTag("provider_card_${provider.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                if (provider.active) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#${provider.priority}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (provider.active) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Model: $effectiveModel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Switch(
                    checked = provider.active,
                    onCheckedChange = onToggleActive,
                    modifier = Modifier.testTag("provider_switch_${provider.id}")
                )
            }

            // Status Badges Row (Connection Status, Auto-Switch Status, Endpoint)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = statusContainerColor,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusTextColor,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("connection_status_${provider.id}")
                    )
                }

                Surface(
                    color = if (provider.active) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (provider.active) "Auto-Switch ON" else "Auto-Switch OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (provider.active) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = ApiCompatibilityEngine.detectProtocol(provider).displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (provider.baseUrl.isNotBlank()) {
                Text(
                    text = provider.baseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val statusMessage = connectionState?.message
            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = ProviderCredentialVault.redactSecrets(statusMessage),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (connectionState.status == ConnectionStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("connection_message_${provider.id}")
                )
            }

            // Masked API Key + Optional Reveal Toggle + Priority Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    val keyDisplay = when {
                        provider.resolvedType == ProviderType.FIREBASE_AI -> "Key: App Check Attested"
                        provider.apiKey.isBlank() -> "Key: None set"
                        revealKey -> "Key: ${provider.apiKey}"
                        else -> "Key: ${ProviderCredentialVault.maskApiKey(provider.apiKey)}"
                    }
                    Text(
                        text = keyDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (provider.resolvedType != ProviderType.FIREBASE_AI && provider.apiKey.isBlank()) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("masked_key_${provider.id}")
                    )
                    if (provider.resolvedType != ProviderType.FIREBASE_AI && provider.apiKey.isNotBlank()) {
                        IconButton(
                            onClick = { revealKey = !revealKey },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reveal_key_${provider.id}")
                        ) {
                            Icon(
                                imageVector = if (revealKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealKey) "Hide API key" else "Reveal API key",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("move_up_${provider.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Move priority up"
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("move_down_${provider.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Move priority down"
                        )
                    }
                }
            }

            // Card Actions: Test Connection, Controller, Edit, Delete
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onTestConnection,
                    enabled = connectionState?.status != ConnectionStatus.TESTING,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("test_connection_${provider.id}")
                ) {
                    if (connectionState?.status == ConnectionStatus.TESTING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Testing…", style = MaterialTheme.typography.labelMedium)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Test Connection", style = MaterialTheme.typography.labelMedium)
                    }
                }

                FilterChip(
                    selected = isController,
                    onClick = onToggleController,
                    label = {
                        Text(
                            text = if (isController) "Controller ★" else "Set Controller",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isController) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Set as Controller AI",
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    modifier = Modifier.testTag("set_controller_${provider.id}")
                )

                OutlinedButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("edit_provider_${provider.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("delete_provider_${provider.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
