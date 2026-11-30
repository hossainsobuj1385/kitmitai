package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.ProviderHealthRecord
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType
import com.example.viewmodel.ExecutionMode

/**
 * Bottom sheet allowing users to switch between Default (Auto-Switch), Final Cloud AI,
 * or any configured AI provider/model with clear priority and health status indicators.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSwitcherBottomSheet(
    providers: List<ProviderConfig>,
    providerHealth: Map<String, ProviderHealthRecord>,
    selectedProviderId: String?,
    controllerProviderId: String?,
    executionMode: ExecutionMode,
    onSelectDefault: () -> Unit,
    onSelectFinalCloud: () -> Unit,
    onSelectGuidedSteps: () -> Unit,
    onSelectProvider: (ProviderConfig) -> Unit,
    onOpenApiSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sortedProviders = providers.sortedWith(
        compareBy<ProviderConfig> { it.priority }.thenBy { it.name.lowercase() }
    )
    val isDefaultSelected = executionMode == ExecutionMode.IDEA_APIS && selectedProviderId == null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Switch AI Model",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${sortedProviders.size} configured model(s) • Ordered by priority",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenApiSettings()
                    },
                    modifier = Modifier.testTag("switcher_manage_models_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Edit Models")
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                // Default Auto-Switch Option
                item(key = "default_auto_switch") {
                    ModelSwitcherOptionCard(
                        badgeText = "DEFAULT",
                        title = "Default (Auto-Switch)",
                        subtitle = "Auto-rotates active models by priority (#1 → #2 → …)",
                        typeLabel = "Smart Priority Routing",
                        statusText = "${sortedProviders.count { it.active && it.resolvedType != ProviderType.FIREBASE_AI }} Idea active",
                        isSelected = isDefaultSelected,
                        isController = false,
                        isHealthy = true,
                        icon = Icons.Rounded.SwapHoriz,
                        onClick = {
                            onSelectDefault()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("switcher_option_default")
                    )
                }

                // Guided Controller Mode
                item(key = "guided_controller_mode") {
                    val controllerName = sortedProviders
                        .firstOrNull { it.id == controllerProviderId }?.name ?: "Auto"
                    ModelSwitcherOptionCard(
                        badgeText = "STEPS",
                        title = "Guided Steps (Controller: $controllerName)",
                        subtitle = "Breaks big tasks into clean steps & picks the best model per step",
                        typeLabel = "Supervisor Orchestration",
                        statusText = "Crash-safe resume",
                        isSelected = executionMode == ExecutionMode.GUIDED_STEPS,
                        isController = true,
                        isHealthy = true,
                        icon = Icons.Rounded.Star,
                        onClick = {
                            onSelectGuidedSteps()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("switcher_option_guided")
                    )
                }

                // Final Cloud AI Option
                item(key = "final_cloud_mode") {
                    ModelSwitcherOptionCard(
                        badgeText = "CLOUD",
                        title = "Final Prompt • KitMit Cloud AI",
                        subtitle = "Built-in Gemini Cloud AI reserved for final high-precision prompts",
                        typeLabel = "Firebase AI Logic",
                        statusText = "Ready",
                        isSelected = executionMode == ExecutionMode.FINAL_CLOUD,
                        isController = false,
                        isHealthy = true,
                        icon = Icons.Rounded.Bolt,
                        onClick = {
                            onSelectFinalCloud()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("switcher_option_final_cloud")
                    )
                }

                if (sortedProviders.isNotEmpty()) {
                    item(key = "divider_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                            Text(
                                text = "Configured Models & Priorities",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                items(sortedProviders, key = { it.id }) { provider ->
                    val health = providerHealth[provider.id]
                    val statusLabel = when {
                        !provider.active -> "Disabled"
                        health?.networkInterrupted == true -> "Offline Paused"
                        health != null && health.isCoolingDown() -> "Cooldown (${health.consecutiveFailures}x)"
                        else -> "Ready"
                    }
                    val isHealthy = provider.active &&
                        health?.networkInterrupted != true &&
                        (health == null || !health.isCoolingDown())

                    val isThisSelected = when (provider.resolvedType) {
                        ProviderType.FIREBASE_AI ->
                            executionMode == ExecutionMode.FINAL_CLOUD ||
                                (executionMode == ExecutionMode.IDEA_APIS && selectedProviderId == provider.id)
                        else ->
                            executionMode == ExecutionMode.IDEA_APIS && selectedProviderId == provider.id
                    }

                    val displayModel = provider.modelName
                        .takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
                        ?: "Auto-detected on connect"

                    ModelSwitcherOptionCard(
                        badgeText = "#${provider.priority}",
                        title = provider.name,
                        subtitle = displayModel,
                        typeLabel = provider.resolvedType.label,
                        statusText = statusLabel,
                        isSelected = isThisSelected,
                        isController = controllerProviderId == provider.id,
                        isHealthy = isHealthy,
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = {
                            onSelectProvider(provider)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("switcher_model_${provider.id}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ModelSwitcherOptionCard(
    badgeText: String,
    title: String,
    subtitle: String,
    typeLabel: String,
    statusText: String,
    isSelected: Boolean,
    isController: Boolean,
    isHealthy: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                },
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isController) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "★ Controller",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• $statusText",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isHealthy) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected model",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
