package com.example.ui.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.ai.ApiCompatibilityEngine
import com.example.data.ai.ConnectionTestResult
import com.example.data.ai.ModelManager
import com.example.data.ai.ProviderCredentialVault
import com.example.data.model.FreeProviderPresets
import com.example.data.model.ProviderConfig
import com.example.data.model.ProviderType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderConfigEditorSheet(
    initial: ProviderConfig,
    onDismiss: () -> Unit,
    onTestConnection: (ProviderConfig, (ConnectionTestResult) -> Unit) -> Unit,
    onSave: (ProviderConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isEditingExisting = initial.id.isNotBlank()
    val sanitizedInitialModel = if (initial.modelName.equals(ModelManager.AUTO_MODEL_MARKER, ignoreCase = true)) {
        ""
    } else {
        initial.modelName
    }

    var name by remember { mutableStateOf(initial.name) }
    var selectedType by remember { mutableStateOf(initial.resolvedType) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var modelName by remember { mutableStateOf(sanitizedInitialModel) }
    var priority by remember { mutableLongStateOf(initial.priority.coerceIn(1L, 1000L)) }
    var active by remember { mutableStateOf(initial.active) }
    var showKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var presetTip by remember { mutableStateOf<String?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTestResult?>(null) }

    fun buildCandidateConfig(): ProviderConfig {
        val trimmedName = name.trim()
        val trimmedUrl = ApiCompatibilityEngine.normalizeBaseUrl(baseUrl)
        val trimmedModel = modelName.trim()
        val resolvedModel = when {
            trimmedModel.isNotBlank() -> trimmedModel
            testResult?.success == true && testResult?.selectedModel?.isNotBlank() == true ->
                testResult!!.selectedModel
            else -> ""
        }
        return initial.copy(
            name = trimmedName,
            providerType = selectedType.name,
            baseUrl = if (selectedType == ProviderType.FIREBASE_AI) "" else trimmedUrl,
            apiKey = if (selectedType == ProviderType.FIREBASE_AI) "" else apiKey.trim(),
            modelName = resolvedModel,
            priority = priority,
            active = active
        )
    }

    fun validateInputs(): String? {
        val trimmedName = name.trim()
        val trimmedUrl = ApiCompatibilityEngine.normalizeBaseUrl(baseUrl)
        val trimmedKey = apiKey.trim()
        return when {
            trimmedName.isEmpty() -> "Enter an AI Provider Name."
            selectedType != ProviderType.FIREBASE_AI &&
                !ApiCompatibilityEngine.isValidHttpUrl(trimmedUrl) -> {
                "Enter a valid API Endpoint / Base URL starting with http:// or https://"
            }
            selectedType != ProviderType.FIREBASE_AI && trimmedKey.isEmpty() -> {
                "Enter an API Key."
            }
            else -> null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (!isEditingExisting) "Add AI Provider" else "Edit AI Provider",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Enter Provider Name, Endpoint URL, and API Key. Models and protocol compatibility are detected automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "Quick Presets",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FreeProviderPresets.all.forEach { preset ->
                    FilterChip(
                        selected = name == preset.providerName && baseUrl == preset.baseUrl,
                        onClick = {
                            name = preset.providerName
                            selectedType = preset.providerType
                            baseUrl = preset.baseUrl
                            modelName = preset.modelName
                            presetTip = preset.freeTierNote
                            validationError = null
                            testResult = null
                        },
                        label = { Text(preset.title) },
                        modifier = Modifier.testTag("preset_chip_${preset.providerName}")
                    )
                }
            }

            if (presetTip != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = presetTip!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Field 1: AI Provider Name
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    validationError = null
                },
                label = { Text("AI Provider Name") },
                placeholder = { Text("e.g., Gemini, Groq, OpenRouter") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("provider_name_input")
            )

            if (selectedType != ProviderType.FIREBASE_AI) {
                // Field 2: API Endpoint / Base URL
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        validationError = null
                        testResult = null
                    },
                    label = { Text("API Endpoint / Base URL") },
                    placeholder = { Text("https://generativelanguage.googleapis.com/v1beta/openai/") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_baseurl_input")
                )

                // Field 3: API Key
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        validationError = null
                        testResult = null
                    },
                    label = { Text("API Key") },
                    placeholder = {
                        Text(
                            if (isEditingExisting && initial.apiKey.isNotBlank()) {
                                "Stored: ${ProviderCredentialVault.maskApiKey(initial.apiKey)} (paste to replace)"
                            } else {
                                "Paste your API key"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showKey = !showKey },
                            modifier = Modifier.testTag("editor_reveal_key_button")
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKey) "Hide API key" else "Show API key"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_apikey_input")
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Built-in Cloud AI uses Firebase App Check — no API endpoint or key required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Optional Advanced Settings (Model override, Protocol override, Priority, Auto-Switch)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { showAdvanced = !showAdvanced }
                    .testTag("editor_advanced_toggle")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Advanced Settings (Optional)",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "Priority #$priority • ${if (active) "Auto-Switch ON" else "Auto-Switch OFF"} • Model: ${modelName.ifBlank { "Auto-detect" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle advanced settings"
                        )
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Protocol Override",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ProviderType.entries.forEach { type ->
                                    FilterChip(
                                        selected = selectedType == type,
                                        onClick = {
                                            selectedType = type
                                            testResult = null
                                        },
                                        label = { Text(type.label) }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = modelName,
                                onValueChange = { modelName = it },
                                label = { Text("Model Override (Optional)") },
                                placeholder = { Text("Leave blank for automatic model discovery") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("provider_model_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Priority Order (1 = First)",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { if (priority > 1L) priority-- },
                                        enabled = priority > 1L
                                    ) { Text("-") }
                                    Text(
                                        text = "#$priority",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    OutlinedButton(
                                        onClick = { if (priority < 1000L) priority++ },
                                        enabled = priority < 1000L
                                    ) { Text("+") }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Active in Smart Auto-Switch",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Switch(checked = active, onCheckedChange = { active = it })
                            }
                        }
                    }
                }
            }

            if (validationError != null) {
                Text(
                    text = ProviderCredentialVault.redactSecrets(validationError!!),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("editor_validation_error")
                )
            }

            if (testResult != null) {
                val res = testResult!!
                Surface(
                    color = if (res.success) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_test_result_card")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = if (res.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (res.success) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (res.success) "Connection Verified" else "Connection Failed",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (res.success) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.testTag("editor_test_result_title")
                            )
                            Text(
                                text = ProviderCredentialVault.redactSecrets(res.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (res.success) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                            if (res.selectedModel.isNotBlank()) {
                                Text(
                                    text = "Model: ${res.selectedModel} • ${res.protocol.displayLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (res.success) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Test Connection before saving
            OutlinedButton(
                onClick = {
                    val err = validateInputs()
                    if (err != null) {
                        validationError = err
                        testResult = null
                        return@OutlinedButton
                    }
                    validationError = null
                    isTestingConnection = true
                    onTestConnection(buildCandidateConfig()) { result ->
                        isTestingConnection = false
                        testResult = result
                        if (result.success && modelName.isBlank() && result.selectedModel.isNotBlank()) {
                            modelName = result.selectedModel
                        }
                    }
                },
                enabled = !isTestingConnection,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_test_connection_button")
            ) {
                if (isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Testing Connection…")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Test Connection")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val err = validateInputs()
                        if (err != null) {
                            validationError = err
                        } else {
                            validationError = null
                            onSave(buildCandidateConfig())
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_provider_button")
                ) {
                    Text("Save Provider")
                }
            }
        }
    }
}
