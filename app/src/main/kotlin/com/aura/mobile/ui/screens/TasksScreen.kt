package com.aura.mobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.ui.AuraViewModel
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@Composable
fun TasksScreen(viewModel: AuraViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Trace", "Skills", "Notes", "Docs")

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1, softWrap = false) }
                )
            }
        }

        when (selectedTab) {
            0 -> ExecutionTraceTab(viewModel)
            1 -> SkillsTab(viewModel)
            2 -> NotesAndRemindersTab(viewModel)
            3 -> DocumentsTab(viewModel)
        }
    }
}

@Composable
private fun SkillsTab(viewModel: AuraViewModel) {
    val customSkills by viewModel.customSkills.collectAsState()
    val skills = viewModel.builtInSkills + customSkills
    var targetInput by remember { mutableStateOf("") }

    val skillPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importSkill(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Autonomous Workflows (${skills.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                OutlinedButton(onClick = { skillPicker.launch(arrayOf("text/*", "application/json", "*/*")) }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" Load Skill")
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = targetInput,
                onValueChange = { targetInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Optional target (e.g. app name or document)") },
                singleLine = true
            )
        }

        items(skills, key = { it.name }) { skill ->
            val isCustom = customSkills.any { it.name == skill.name }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isCustom) "${skill.name} · Custom" else skill.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("v${skill.version}", style = MaterialTheme.typography.labelSmall)
                            if (isCustom) {
                                IconButton(onClick = { viewModel.removeCustomSkill(skill.name) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete custom skill")
                                }
                            }
                        }
                    }
                    Text(skill.description, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "Steps: ${skill.steps.joinToString(" → ") { it.tool }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.runSkillNow(skill.name, targetInput) }) {
                            Text("Run Now")
                        }
                        OutlinedButton(onClick = { viewModel.runSkillInBackground(skill.name, targetInput) }) {
                            Text("Run in Background")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExecutionTraceTab(viewModel: AuraViewModel) {
    val tasks by viewModel.tasks.collectAsState()
    val auditEvents by viewModel.auditEvents.collectAsState()
    val settings by viewModel.settings.collectAsState()
    var expandedTaskId by remember { mutableStateOf<String?>(null) }

    val succeededCount = tasks.count { it.status == TaskStatus.SUCCEEDED }
    val totalTools = tasks.sumOf { it.toolCallCount }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Executive Telemetry & Governance",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Network: ${if (settings.onlineToolsEnabled) "Online Tools Enabled" else "Blocked (100% Offline)"} · Runtime: ${settings.activeModelName.substringBeforeLast('.')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Succeeded: $succeededCount/${tasks.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text("Tools Run: $totalTools", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text("Audit Events: ${auditEvents.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (tasks.isEmpty()) {
            item {
                Text(
                    "No tasks executed yet. Send a request in Chat to see the bounded agent trace.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        items(tasks, key = { it.id }) { task ->
            val isExpanded = expandedTaskId == task.id
            val steps by viewModel.observeTaskSteps(task.id).collectAsState(initial = emptyList())

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedTaskId = if (isExpanded) null else task.id }
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = task.status.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${task.currentStep} steps · ${task.toolCallCount} tools",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(task.userRequest, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    task.errorMessage?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }

                    if (task.status == TaskStatus.PAUSED || task.status == TaskStatus.QUEUED) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.resumeTask(task.id) }) {
                                Text("Resume")
                            }
                            OutlinedButton(onClick = { viewModel.resumeTaskInBackground(task.id) }) {
                                Text("Run in Background")
                            }
                        }
                    }

                    if (isExpanded && steps.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        steps.forEach { step ->
                            Text(
                                text = "[${step.stepIndex}] ${step.type.name}: ${step.title}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesAndRemindersTab(viewModel: AuraViewModel) {
    val notes by viewModel.notes.collectAsState()
    val reminders by viewModel.reminders.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Reminders (${reminders.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (reminders.isEmpty()) {
            item { Text("No reminders yet.", style = MaterialTheme.typography.bodySmall) }
        }
        items(reminders, key = { it.id }) { reminder ->
            val local = reminder.dueAt.toLocalDateTime(TimeZone.currentSystemDefault())
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(reminder.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${reminder.status.name} · ${local.date} ${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (reminder.status == ReminderStatus.SCHEDULED) {
                        IconButton(onClick = { viewModel.completeReminder(reminder) }) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Complete reminder")
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Text("Notes (${notes.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (notes.isEmpty()) {
            item { Text("No notes yet.", style = MaterialTheme.typography.bodySmall) }
        }
        items(notes, key = { it.id }) { note ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(note.title, fontWeight = FontWeight.SemiBold)
                        Text(note.body, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    }
                    IconButton(onClick = { viewModel.deleteNote(note) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete note")
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentsTab(viewModel: AuraViewModel) {
    val documents by viewModel.documents.collectAsState()
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importDocument(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(onClick = { picker.launch(arrayOf("text/*", "application/pdf", "*/*")) }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text(" Select Document (SAF)")
            }
        }
        if (documents.isEmpty()) {
            item {
                Text(
                    "No documents selected. AURA only reads files you explicitly pick via Android's Storage Access Framework.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        items(documents, key = { it.id }) { doc ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(doc.displayName, fontWeight = FontWeight.SemiBold)
                        Text("${doc.mimeType} · ${doc.sizeBytes} bytes", style = MaterialTheme.typography.labelSmall)
                        Text(doc.extractedText.take(160), style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    }
                    IconButton(onClick = { viewModel.removeDocument(doc.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove document")
                    }
                }
            }
        }
    }
}
