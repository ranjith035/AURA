package com.aura.mobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.mobile.BuildConfig
import com.aura.mobile.core.data.preferences.ThemeMode
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.ui.AuraViewModel

@Composable
fun SettingsScreen(viewModel: AuraViewModel) {
    val settings by viewModel.settings.collectAsState()
    val auditEvents by viewModel.auditEvents.collectAsState()
    val isModelLoading by viewModel.isModelLoading.collectAsState()
    val modelStatusMessage by viewModel.modelStatusMessage.collectAsState()

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importModelFile(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }

        item {
            Text("Model & Runtime", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Active Model: ${settings.activeModelName}", fontWeight = FontWeight.SemiBold)
                    settings.activeModelSha256?.let { sha ->
                        Text("SHA-256: ${sha.take(24)}...", style = MaterialTheme.typography.labelSmall)
                    }
                    if (isModelLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    modelStatusMessage?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { modelPicker.launch(arrayOf("*/*")) },
                            enabled = !isModelLoading
                        ) {
                            Text(if (isModelLoading) "Loading..." else "Import Local Model")
                        }
                        if (settings.activeModelPath != null) {
                            OutlinedButton(
                                onClick = { viewModel.resetToBuiltinModel() },
                                enabled = !isModelLoading
                            ) {
                                Text("Use Built-in")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Safety & Voice Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingToggleRow(
                        title = "Require approval for reversible writes",
                        checked = settings.requireApprovalForReversibleWrites,
                        onCheckedChange = { viewModel.setRequireApprovalForWrites(it) }
                    )
                    SettingToggleRow(
                        title = "Automatic memory extraction",
                        checked = settings.autoMemoryExtraction,
                        onCheckedChange = { viewModel.setAutoMemoryExtraction(it) }
                    )
                    SettingToggleRow(
                        title = "Voice text-to-speech responses",
                        checked = settings.voiceTtsEnabled,
                        onCheckedChange = { viewModel.setVoiceTtsEnabled(it) }
                    )
                    SettingToggleRow(
                        title = "Online Web Tools (web.search / web.fetch)",
                        checked = settings.onlineToolsEnabled,
                        onCheckedChange = { viewModel.setOnlineToolsEnabled(it) }
                    )
                    Text(
                        text = if (settings.onlineToolsEnabled) {
                            "Online tools enabled: web.search and web.fetch are permitted and audit-logged."
                        } else {
                            "Offline mode: PolicyEngine blocks all network tools."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.onlineToolsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Text("Custom System Prompt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                var promptDraft by remember { mutableStateOf(settings.customSystemPrompt) }
                var savedNotice by remember { mutableStateOf(false) }

                LaunchedEffect(settings.customSystemPrompt) {
                    if (promptDraft.isEmpty() && settings.customSystemPrompt.isNotEmpty()) {
                        promptDraft = settings.customSystemPrompt
                    }
                }

                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingToggleRow(
                        title = "Enable custom system prompt",
                        checked = settings.customSystemPromptEnabled,
                        onCheckedChange = { viewModel.setCustomSystemPromptEnabled(it) }
                    )
                    if (settings.customSystemPromptEnabled) {
                        OutlinedTextField(
                            value = promptDraft,
                            onValueChange = {
                                promptDraft = it
                                savedNotice = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("System Prompt (15-20 lines supported)") },
                            placeholder = { Text("Enter custom persona, tone, domain rules, or response format...") },
                            minLines = 8,
                            maxLines = 20
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    viewModel.setCustomSystemPrompt(promptDraft)
                                    savedNotice = true
                                }
                            ) {
                                Text("Save Prompt")
                            }
                            OutlinedButton(
                                onClick = {
                                    promptDraft = ""
                                    viewModel.setCustomSystemPrompt("")
                                    savedNotice = false
                                }
                            ) {
                                Text("Clear")
                            }
                            if (savedNotice) {
                                Text(
                                    text = "Saved",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Accessibility UI Bridge (Opt-in)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                val enabled = viewModel.isAccessibilityEnabled()
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (enabled) "Status: Connected" else "Status: Disabled",
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Lets AURA inspect active screen UI elements and (x, y) coordinates for automation. Password fields are never read, and taps require your approval.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = { viewModel.openAccessibilitySettings() }) {
                        Text(if (enabled) "Manage in Android Settings" else "Enable in Android Settings")
                    }
                }
            }
        }

        item {
            Text("Capability Registry", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(Capability.entries) { cap ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cap.label, fontWeight = FontWeight.Medium)
                        Text(cap.id, style = MaterialTheme.typography.labelSmall)
                    }
                    Switch(
                        checked = cap in settings.grantedCapabilities,
                        onCheckedChange = { enabled -> viewModel.setCapabilityEnabled(cap, enabled) }
                    )
                }
            }
        }

        item {
            Text("Data Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.exportConversations() }) {
                    Text("Export Chat JSON")
                }
                OutlinedButton(onClick = { viewModel.clearConversations() }) {
                    Text("Clear Chat History")
                }
            }
        }

        item {
            Text("Local Audit Log (${auditEvents.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(auditEvents.take(25), key = { it.id }) { event ->
            Text(
                text = "[${event.eventType}] ${event.detail}",
                style = MaterialTheme.typography.bodySmall
            )
        }

        item {
            Text("About AURA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "AURA — Autonomous User-centric Runtime Assistant",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} · Offline-First Android AI Agent",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Runs local models via LiteRT-LM (.litertlm) and MediaPipe GenAI (.task/.bin) with bounded multi-step execution, Room FTS4 memory, WorkManager background tasks, and opt-in Accessibility & Web tools.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "License: Apache-2.0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
