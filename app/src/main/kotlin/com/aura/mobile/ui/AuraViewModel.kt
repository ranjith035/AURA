package com.aura.mobile.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aura.mobile.core.data.preferences.AuraSettingsState
import com.aura.mobile.core.data.preferences.ThemeMode
import com.aura.mobile.core.domain.agent.AgentRunEvent
import com.aura.mobile.core.domain.agent.MemoryExtractor
import com.aura.mobile.core.domain.inference.InferenceMetrics
import com.aura.mobile.core.domain.inference.ModelConfig
import com.aura.mobile.core.domain.model.AgentTask
import com.aura.mobile.core.domain.model.ApprovalRequest
import com.aura.mobile.core.domain.model.AuditEvent
import com.aura.mobile.core.domain.model.ChatMessage
import com.aura.mobile.core.domain.model.MemoryCategory
import com.aura.mobile.core.domain.model.MemoryItem
import com.aura.mobile.core.domain.model.MessageRole
import com.aura.mobile.core.domain.model.NoteItem
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.SkillDefinition
import com.aura.mobile.core.domain.model.TaskStep
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.SecurityPolicyConfig
import com.aura.mobile.core.domain.skills.SkillRunOutcome
import com.aura.mobile.di.AppContainer
import com.aura.mobile.voice.VoiceUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import java.util.UUID

data class ChatUiState(
    val conversationId: String = "default-conversation",
    val isGenerating: Boolean = false,
    val activeTaskId: String? = null,
    val streamingText: String = "",
    val lastMetrics: InferenceMetrics? = null,
    val statusBanner: String? = null
)

class AuraViewModel(private val container: AppContainer) : ViewModel() {

    private val _chatState = MutableStateFlow(ChatUiState())
    val chatState: StateFlow<ChatUiState> = _chatState.asStateFlow()

    private val _exportedJson = MutableStateFlow<String?>(null)
    val exportedJson: StateFlow<String?> = _exportedJson.asStateFlow()

    private val _isModelLoading = MutableStateFlow(false)
    val isModelLoading: StateFlow<Boolean> = _isModelLoading.asStateFlow()

    private val _modelStatusMessage = MutableStateFlow<String?>(null)
    val modelStatusMessage: StateFlow<String?> = _modelStatusMessage.asStateFlow()

    private val _proposedMemory = MutableStateFlow<MemoryItem?>(null)
    val proposedMemory: StateFlow<MemoryItem?> = _proposedMemory.asStateFlow()

    private var speakNextResponse = false

    private var activeRunJob: Job? = null

    val messages: StateFlow<List<ChatMessage>> = container.conversationRepository
        .observeMessages("default-conversation")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tasks: StateFlow<List<AgentTask>> = container.taskRepository
        .observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingApprovals: StateFlow<List<ApprovalRequest>> = container.taskRepository
        .observePendingApprovals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memories: StateFlow<List<MemoryItem>> = container.memoryRepository
        .observeMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val notes: StateFlow<List<NoteItem>> = container.noteRepository
        .observeNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reminders: StateFlow<List<ReminderItem>> = container.reminderRepository
        .observeReminders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val documents: StateFlow<List<SelectedDocument>> = container.documentRepository
        .observeDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val auditEvents: StateFlow<List<AuditEvent>> = container.auditRepository
        .observeAuditEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<AuraSettingsState> = container.preferences
        .settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AuraSettingsState())

    val voiceState: StateFlow<VoiceUiState> = container.voiceController.state

    val builtInSkills: List<SkillDefinition> = container.skillRegistry.builtInSkills
    val customSkills: StateFlow<List<SkillDefinition>> = container.skillRegistry.customSkills

    fun importSkill(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val skill = container.safDocumentImporter.importSkillFile(uri)
                container.skillRegistry.registerCustomSkill(skill)
                container.auditRepository.log(null, "SKILL_IMPORTED", "Imported skill '${skill.name}' v${skill.version}")
                _chatState.value = _chatState.value.copy(statusBanner = "Imported skill: ${skill.name}")
            }.onFailure { err ->
                _chatState.value = _chatState.value.copy(statusBanner = "Skill import failed: ${err.message}")
            }
        }
    }

    fun removeCustomSkill(name: String) {
        viewModelScope.launch {
            container.skillRegistry.removeCustomSkill(name)
            container.safDocumentImporter.deleteSavedSkill(name)
            container.auditRepository.log(null, "SKILL_REMOVED", "Removed custom skill '$name'")
        }
    }

    fun runSkillNow(skillName: String, target: String = "") {
        val convId = _chatState.value.conversationId
        viewModelScope.launch {
            _chatState.value = _chatState.value.copy(isGenerating = true, statusBanner = "Running skill: $skillName")
            when (val outcome = container.skillRunner.runSkill(convId, skillName, target)) {
                is SkillRunOutcome.Succeeded -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = outcome.summary,
                            timestamp = Clock.System.now(),
                            taskId = outcome.task.id
                        )
                    )
                }
                is SkillRunOutcome.AwaitingApproval -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = "Skill '$skillName' is waiting for your approval below.",
                            timestamp = Clock.System.now(),
                            taskId = outcome.task.id
                        )
                    )
                }
                is SkillRunOutcome.Failed -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = "Skill failed: ${outcome.reason}",
                            timestamp = Clock.System.now(),
                            taskId = outcome.task.id
                        )
                    )
                }
            }
            _chatState.value = _chatState.value.copy(isGenerating = false, statusBanner = null)
        }
    }

    fun runSkillInBackground(skillName: String, target: String = "") {
        container.enqueueBackgroundSkill(skillName, target)
        _chatState.value = _chatState.value.copy(
            statusBanner = "Queued '$skillName' in background (WorkManager). Notification will arrive shortly."
        )
    }

    init {
        viewModelScope.launch {
            val conv = container.conversationRepository.getOrCreateDefaultConversation()
            _chatState.value = _chatState.value.copy(conversationId = conv.id)
        }
    }

    fun observeTaskSteps(taskId: String): Flow<List<TaskStep>> =
        container.taskRepository.observeSteps(taskId)

    fun sendMessageFromVoice(recognizedText: String) {
        speakNextResponse = true
        sendMessage(recognizedText)
    }

    fun sendMessage(text: String, imageUri: Uri? = null) {
        val trimmed = text.trim()
        if ((trimmed.isBlank() && imageUri == null) || _chatState.value.isGenerating) return
        val promptText = trimmed.ifBlank { "Describe this image and extract any key details." }
        container.voiceController.clearPreview()

        val convId = _chatState.value.conversationId
        activeRunJob = viewModelScope.launch {
            val localImagePath = imageUri?.let {
                runCatching { container.safDocumentImporter.importImageToCache(it) }.getOrNull()
            }
            val msgId = UUID.randomUUID().toString()
            val userMsg = ChatMessage(
                id = msgId,
                conversationId = convId,
                role = MessageRole.USER,
                content = promptText,
                timestamp = Clock.System.now(),
                imagePath = localImagePath
            )
            container.conversationRepository.addMessage(userMsg)

            MemoryExtractor.extractCandidate(promptText, msgId)?.let { candidate ->
                if (settings.value.autoMemoryExtraction) {
                    container.memoryRepository.addMemory(candidate.copy(userApproved = true))
                    container.auditRepository.log(null, "MEMORY_LEARNED", "Auto-saved: ${candidate.content}")
                } else {
                    _proposedMemory.value = candidate
                }
            }

            _chatState.value = _chatState.value.copy(
                isGenerating = true,
                streamingText = "",
                statusBanner = null
            )

            collectAgentFlow(
                convId = convId,
                flow = container.agentRuntime.executeNewRequest(convId, promptText, localImagePath)
            )
        }
    }

    fun resolveApproval(approvalId: String, approved: Boolean) {
        val convId = _chatState.value.conversationId
        activeRunJob = viewModelScope.launch {
            _chatState.value = _chatState.value.copy(isGenerating = true, streamingText = "")
            collectAgentFlow(
                convId = convId,
                flow = container.agentRuntime.resumeAfterApproval(approvalId, approved)
            )
        }
    }

    fun queueMessageInBackground(text: String, imageUri: Uri? = null) {
        val trimmed = text.trim()
        if (trimmed.isBlank() && imageUri == null) return
        val promptText = trimmed.ifBlank { "Describe this image and extract any key details." }
        container.voiceController.clearPreview()

        val convId = _chatState.value.conversationId
        viewModelScope.launch {
            val localImagePath = imageUri?.let {
                runCatching { container.safDocumentImporter.importImageToCache(it) }.getOrNull()
            }
            container.conversationRepository.addMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = promptText,
                    timestamp = Clock.System.now(),
                    imagePath = localImagePath
                )
            )
            val queued = container.agentRuntime.enqueueTask(convId, promptText, localImagePath)
            container.enqueueBackgroundTask(queued.id)
            _chatState.value = _chatState.value.copy(
                statusBanner = "Queued in background (WorkManager). You can close AURA."
            )
        }
    }

    fun resumeTask(taskId: String) {
        val convId = _chatState.value.conversationId
        activeRunJob = viewModelScope.launch {
            _chatState.value = _chatState.value.copy(isGenerating = true, streamingText = "")
            collectAgentFlow(
                convId = convId,
                flow = container.agentRuntime.resumeTask(taskId)
            )
        }
    }

    fun resumeTaskInBackground(taskId: String) {
        container.enqueueBackgroundTask(taskId)
        _chatState.value = _chatState.value.copy(
            statusBanner = "Scheduled background resume for task."
        )
    }

    private suspend fun collectAgentFlow(convId: String, flow: Flow<AgentRunEvent>) {
        flow.collect { event ->
            when (event) {
                is AgentRunEvent.TaskStarted -> {
                    _chatState.value = _chatState.value.copy(activeTaskId = event.taskId)
                }
                is AgentRunEvent.StepRecorded -> {
                    _chatState.value = _chatState.value.copy(statusBanner = event.step.title)
                }
                is AgentRunEvent.TokenStreamed -> {
                    _chatState.value = _chatState.value.copy(
                        streamingText = _chatState.value.streamingText + event.token
                    )
                }
                is AgentRunEvent.ApprovalRequired -> {
                    _chatState.value = _chatState.value.copy(
                        isGenerating = false,
                        streamingText = "",
                        statusBanner = "Waiting for your approval: ${event.request.toolName}"
                    )
                }
                is AgentRunEvent.Completed -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = event.answer,
                            timestamp = Clock.System.now(),
                            taskId = event.task.id
                        )
                    )
                    _chatState.value = _chatState.value.copy(
                        isGenerating = false,
                        activeTaskId = null,
                        streamingText = "",
                        lastMetrics = event.metrics,
                        statusBanner = null
                    )
                    if (settings.value.voiceTtsEnabled && speakNextResponse) {
                        speakNextResponse = false
                        container.voiceController.speak(event.answer)
                    }
                }
                is AgentRunEvent.Failed -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = "Task failed: ${event.error}",
                            timestamp = Clock.System.now(),
                            taskId = event.task.id
                        )
                    )
                    _chatState.value = _chatState.value.copy(
                        isGenerating = false,
                        activeTaskId = null,
                        streamingText = "",
                        statusBanner = null
                    )
                }
                is AgentRunEvent.Cancelled -> {
                    container.conversationRepository.addMessage(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = convId,
                            role = MessageRole.ASSISTANT,
                            content = "Generation stopped.",
                            timestamp = Clock.System.now(),
                            taskId = event.task.id
                        )
                    )
                    _chatState.value = _chatState.value.copy(
                        isGenerating = false,
                        activeTaskId = null,
                        streamingText = "",
                        statusBanner = null
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        val taskId = _chatState.value.activeTaskId
        if (taskId != null) {
            container.agentRuntime.cancelTask(taskId)
        }
        viewModelScope.launch {
            container.modelProvider.cancel()
        }
        activeRunJob?.cancel()
        _chatState.value = _chatState.value.copy(
            isGenerating = false,
            activeTaskId = null,
            streamingText = "",
            statusBanner = null
        )
    }

    // --- Voice controls ---
    fun startVoiceInput(onRecognized: (String) -> Unit) {
        container.voiceController.startListening(onRecognized)
    }

    fun stopVoiceInput() = container.voiceController.stopListening()
    fun speakText(text: String) = container.voiceController.speak(text)
    fun stopSpeaking() = container.voiceController.stopSpeaking()

    // --- Memory controls ---
    fun addMemory(content: String, category: MemoryCategory) {
        if (content.isBlank()) return
        viewModelScope.launch {
            val now = Clock.System.now()
            container.memoryRepository.addMemory(
                MemoryItem(
                    id = UUID.randomUUID().toString(),
                    content = content.trim(),
                    category = category,
                    sourceType = "user_manual",
                    sourceId = "memory_inspector",
                    createdAt = now,
                    lastConfirmedAt = now,
                    userApproved = true
                )
            )
        }
    }

    fun togglePinMemory(item: MemoryItem) {
        viewModelScope.launch {
            container.memoryRepository.updateMemory(item.copy(pinned = !item.pinned))
        }
    }

    fun toggleMarkIncorrect(item: MemoryItem) {
        viewModelScope.launch {
            container.memoryRepository.updateMemory(item.copy(markedIncorrect = !item.markedIncorrect))
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { container.memoryRepository.deleteMemory(id) }
    }

    fun exportMemories() {
        viewModelScope.launch {
            _exportedJson.value = container.memoryRepository.exportMemoriesJson()
        }
    }

    fun exportConversations() {
        viewModelScope.launch {
            _exportedJson.value = container.conversationRepository.exportConversationsJson()
        }
    }

    fun dismissExportDialog() {
        _exportedJson.value = null
    }

    fun approveProposedMemory() {
        val item = _proposedMemory.value ?: return
        _proposedMemory.value = null
        viewModelScope.launch {
            container.memoryRepository.addMemory(item.copy(userApproved = true))
            container.auditRepository.log(null, "MEMORY_APPROVED", "Saved memory: ${item.content}")
        }
    }

    fun dismissProposedMemory() {
        _proposedMemory.value = null
    }

    fun clearConversations() {
        viewModelScope.launch {
            container.conversationRepository.clearConversations()
            val conv = container.conversationRepository.getOrCreateDefaultConversation()
            _chatState.value = _chatState.value.copy(conversationId = conv.id)
        }
    }

    // --- Notes, Reminders & SAF Documents ---
    fun completeReminder(reminder: ReminderItem) {
        viewModelScope.launch {
            container.reminderRepository.updateReminderStatus(reminder.id, ReminderStatus.COMPLETED)
            container.reminderScheduler.cancelReminder(reminder.id)
        }
    }

    fun deleteNote(note: NoteItem) {
        viewModelScope.launch {
            container.noteRepository.deleteNoteByTitleOrId(note.id)
        }
    }

    fun importDocument(uri: Uri) {
        viewModelScope.launch {
            val doc = container.safDocumentImporter.importDocument(uri)
            container.documentRepository.addDocument(doc)
            container.auditRepository.log(null, "DOCUMENT_IMPORTED", "Imported ${doc.displayName}")
        }
    }

    fun removeDocument(id: String) {
        viewModelScope.launch {
            container.documentRepository.removeDocument(id)
        }
    }

    // --- Settings & Model Import ---
    fun importModelFile(uri: Uri) {
        viewModelScope.launch {
            _isModelLoading.value = true
            _modelStatusMessage.value = "Importing & verifying SHA-256..."
            runCatching {
                val imported = container.safDocumentImporter.importModelFile(uri)
                _modelStatusMessage.value = "Loading ${imported.displayName} into runtime..."
                container.modelProvider.load(
                    ModelConfig(
                        id = "imported-gemma",
                        displayName = imported.displayName,
                        filePath = imported.localPath,
                        expectedSha256 = imported.sha256,
                        format = "mediapipe-task"
                    )
                )
                container.preferences.setImportedModel(imported.displayName, imported.localPath, imported.sha256)
                container.auditRepository.log(
                    null,
                    "MODEL_IMPORTED",
                    "Loaded ${imported.displayName} (SHA-256: ${imported.sha256.take(12)}...)"
                )
                _modelStatusMessage.value = "Ready: ${imported.displayName}"
            }.onFailure { err ->
                _modelStatusMessage.value = "Load failed: ${err.message}"
                container.auditRepository.log(
                    null,
                    "MODEL_LOAD_FAILED",
                    "Failed to load imported model: ${err.message}"
                )
            }
            _isModelLoading.value = false
        }
    }

    fun resetToBuiltinModel() {
        viewModelScope.launch {
            _isModelLoading.value = true
            container.preferences.resetToBuiltinModel()
            container.modelProvider.load(
                ModelConfig(id = "builtin-offline", displayName = "AURA Built-in Offline")
            )
            _modelStatusMessage.value = "Switched to Built-in Offline provider"
            container.auditRepository.log(null, "MODEL_RESET", "Switched to built-in offline provider.")
            _isModelLoading.value = false
        }
    }

    fun setRequireApprovalForWrites(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setRequireApprovalForWrites(enabled)
            syncPolicy()
        }
    }

    fun setAutoMemoryExtraction(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setAutoMemoryExtraction(enabled) }
    }

    fun setVoiceTtsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setVoiceTtsEnabled(enabled) }
    }

    fun setOnlineToolsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setOnlineToolsEnabled(enabled) }
    }

    fun setCustomSystemPromptEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setCustomSystemPromptEnabled(enabled) }
    }

    fun setCustomSystemPrompt(prompt: String) {
        viewModelScope.launch { container.preferences.setCustomSystemPrompt(prompt) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.preferences.setThemeMode(mode) }
    }

    fun isAccessibilityEnabled(): Boolean = container.accessibilityBridge.isServiceEnabled()

    fun openAccessibilitySettings() = container.accessibilityBridge.openAccessibilitySettings()

    fun setCapabilityEnabled(capability: Capability, enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setCapabilityEnabled(capability, enabled)
            syncPolicy()
        }
    }

    private fun syncPolicy() {
        val current = settings.value
        container.policyEngine.updateConfig(
            SecurityPolicyConfig(
                grantedCapabilities = current.grantedCapabilities,
                requireApprovalForReversibleWrites = current.requireApprovalForReversibleWrites
            )
        )
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AuraViewModel(container) as T
    }
}
