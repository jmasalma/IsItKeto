package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.preferences.ApiKeyStatus
import com.example.data.preferences.GeminiModelOptions
import com.example.data.preferences.ScanEngineMode
import com.example.ui.KeyTestState
import com.example.ui.theme.LocalKetoColors

@Composable
fun SettingsDialog(
    scanEngineMode: ScanEngineMode,
    apiKeyStatus: ApiKeyStatus,
    currentUserKey: String?,
    selectedModel: String,
    autoFallbackEnabled: Boolean,
    keyTestState: KeyTestState,
    onSelectScanEngineMode: (ScanEngineMode) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestApiKey: (String) -> Unit,
    onClearKeyTestState: () -> Unit,
    onSelectModel: (String) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val ketoColors = LocalKetoColors.current
    var keyInput by remember(currentUserKey) { mutableStateOf(currentUserKey.orEmpty()) }
    var showKey by remember { mutableStateOf(false) }

    val (statusLabel, statusBg, statusBorder, statusFg, statusIcon) = when {
        scanEngineMode == ScanEngineMode.ON_DEVICE -> SettingsStatusStyle(
            label = "On-Device Mode ($0 Offline OCR & Vision)",
            bg = ketoColors.ketoBg,
            border = ketoColors.ketoBorder,
            fg = ketoColors.ketoFg,
            icon = KetoIcons.PhoneAndroid()
        )
        apiKeyStatus is ApiKeyStatus.UserKey -> SettingsStatusStyle(
            label = "Enhanced AI Active: Encrypted BYOK Key",
            bg = ketoColors.ketoBg,
            border = ketoColors.ketoBorder,
            fg = ketoColors.ketoFg,
            icon = Icons.Filled.CheckCircle
        )
        apiKeyStatus is ApiKeyStatus.BuildConfigFallback -> SettingsStatusStyle(
            label = "Enhanced AI Active: Build Secrets Key",
            bg = ketoColors.ketoBg,
            border = ketoColors.ketoBorder,
            fg = ketoColors.ketoFg,
            icon = Icons.Filled.CheckCircle
        )
        scanEngineMode == ScanEngineMode.AUTO -> SettingsStatusStyle(
            label = "Auto: Using On-Device Mode ($0, No Key Needed)",
            bg = ketoColors.ketoBg,
            border = ketoColors.ketoBorder,
            fg = ketoColors.ketoFg,
            icon = KetoIcons.PhoneAndroid()
        )
        else -> SettingsStatusStyle(
            label = "Enhanced AI Selected — Add Key Below",
            bg = ketoColors.moderateBg,
            border = ketoColors.moderateBorder,
            fg = ketoColors.moderateFg,
            icon = Icons.Filled.Warning
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = KetoIcons.Key(),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(stringResource(R.string.settings_title))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = statusBg,
                    border = BorderStroke(1.dp, statusBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusFg,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = statusFg
                        )
                    }
                }

                Text(
                    text = "Scan Engine Mode",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val engineOptions = listOf(
                    ScanEngineMode.AUTO to "Auto (Gemini AI if key set, else $0 On-Device)",
                    ScanEngineMode.ON_DEVICE to "On-Device Only ($0 Offline OCR & Vision)",
                    ScanEngineMode.GEMINI_BYOK to "Enhanced AI (Gemini BYOK only)"
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    engineOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectScanEngineMode(mode) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = scanEngineMode == mode,
                                onClick = { onSelectScanEngineMode(mode) }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = "Optional Enhanced AI (Gemini BYOK)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "No API key is required for On-Device Mode. Optionally paste a free Google AI Studio key (aistudio.google.com) for cloud vision parsing on complex labels ($0 on Free Tier projects with no billing attached).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = keyInput,
                    onValueChange = {
                        keyInput = it
                        onClearKeyTestState()
                    },
                    label = { Text("Google AI Studio API Key (Optional)") },
                    placeholder = { Text("AIza...") },
                    singleLine = true,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) KetoIcons.VisibilityOff() else KetoIcons.Visibility(),
                                contentDescription = if (showKey) "Hide key" else "Show key"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_api_key_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onSaveApiKey(keyInput) },
                        enabled = keyInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_save_key_button")
                    ) {
                        Text("Save Key")
                    }
                    if (!currentUserKey.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                keyInput = ""
                                onClearApiKey()
                            },
                            modifier = Modifier.testTag("settings_clear_key_button")
                        ) {
                            Text("Clear")
                        }
                    }
                }

                val canTestKey = (keyInput.isNotBlank() || apiKeyStatus is ApiKeyStatus.BuildConfigFallback) &&
                    keyTestState !is KeyTestState.Testing
                OutlinedButton(
                    onClick = { onTestApiKey(keyInput) },
                    enabled = canTestKey,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_test_key_button")
                ) {
                    if (keyTestState is KeyTestState.Testing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Testing connection…")
                    } else {
                        Text("Test Key & Connection")
                    }
                }

                when (keyTestState) {
                    is KeyTestState.Success -> {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ketoColors.ketoBg,
                            border = BorderStroke(1.dp, ketoColors.ketoBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_test_key_result")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Connection succeeded",
                                    tint = ketoColors.ketoFg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = keyTestState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ketoColors.ketoFg
                                )
                            }
                        }
                    }
                    is KeyTestState.Failure -> {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_test_key_result")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Connection failed",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = keyTestState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                    KeyTestState.Idle, KeyTestState.Testing -> Unit
                }

                Text(
                    text = "Gemini Free-Tier Model",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GeminiModelOptions.supportedModels.forEach { (modelId, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectModel(modelId) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedModel == modelId,
                                onClick = { onSelectModel(modelId) }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Auto-Fallback on timeout / 429 / 503",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Retry once with a backup free-tier model (e.g. gemini-3.5-flash-lite) if your primary model times out or hits a transient limit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoFallbackEnabled,
                        onCheckedChange = onToggleAutoFallback,
                        modifier = Modifier.testTag("settings_fallback_switch")
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "On-Device Mode runs 100% offline. Optional keys are encrypted via Android Keystore. Pantry & bowls stay text-only on-device (zero images saved).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.nutrition_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("settings_nutrition_disclaimer")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

private data class SettingsStatusStyle(
    val label: String,
    val bg: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val fg: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)
