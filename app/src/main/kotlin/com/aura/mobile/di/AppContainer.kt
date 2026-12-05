package com.aura.mobile.di

import android.content.Context
import com.aura.mobile.accessibility.AndroidAccessibilityBridge
import com.aura.mobile.apps.AndroidAppLauncherBridge
import com.aura.mobile.web.AndroidWebClientBridge
import com.aura.mobile.core.data.local.AuraDatabase
import com.aura.mobile.core.data.preferences.AuraPreferences
import com.aura.mobile.core.data.repository.RoomAuditRepository
import com.aura.mobile.core.data.repository.RoomConversationRepository
import com.aura.mobile.core.data.repository.RoomDocumentRepository
import com.aura.mobile.core.data.repository.RoomMemoryRepository
import com.aura.mobile.core.data.repository.RoomNoteRepository
import com.aura.mobile.core.data.repository.RoomReminderRepository
import com.aura.mobile.core.data.repository.RoomTaskRepository
import com.aura.mobile.core.domain.agent.AgentRuntime
import com.aura.mobile.core.domain.inference.LocalHeuristicModelProvider
import com.aura.mobile.core.domain.inference.ModelConfig
import com.aura.mobile.core.domain.inference.ModelProvider
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.inference.LiteRtLmModelProvider
import com.aura.mobile.inference.MediaPipeGemmaProvider
import com.aura.mobile.inference.SwitchableModelProvider
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.PolicyEngine
import com.aura.mobile.core.domain.security.SecurityPolicyConfig
import com.aura.mobile.core.domain.skills.SkillRegistry
import com.aura.mobile.core.domain.skills.SkillRunner
import com.aura.mobile.core.domain.skills.SkillsListTool
import com.aura.mobile.core.domain.skills.SkillsRunTool
import com.aura.mobile.core.domain.tool.AppsLaunchTool
import com.aura.mobile.core.domain.tool.AppsListTool
import com.aura.mobile.core.domain.tool.FilesExtractTextTool
import com.aura.mobile.core.domain.tool.FilesListSelectedTool
import com.aura.mobile.core.domain.tool.FilesSearchTool
import com.aura.mobile.core.domain.tool.FilesSummarizeTool
import com.aura.mobile.core.domain.tool.IntentsCreateCalendarEventTool
import com.aura.mobile.core.domain.tool.IntentsMapsSearchTool
import com.aura.mobile.core.domain.tool.IntentsOpenUrlTool
import com.aura.mobile.core.domain.tool.IntentsShareTextTool
import com.aura.mobile.core.domain.tool.ScreenClickTextTool
import com.aura.mobile.core.domain.tool.ScreenReadHierarchyTool
import com.aura.mobile.core.domain.tool.ScreenTapTool
import com.aura.mobile.core.domain.tool.NotesCreateTool
import com.aura.mobile.core.domain.tool.NotesDeleteTool
import com.aura.mobile.core.domain.tool.NotesGetTool
import com.aura.mobile.core.domain.tool.NotesSearchTool
import com.aura.mobile.core.domain.tool.NotesUpdateTool
import com.aura.mobile.core.domain.tool.RemindersCancelTool
import com.aura.mobile.core.domain.tool.RemindersCompleteTool
import com.aura.mobile.core.domain.tool.RemindersCreateTool
import com.aura.mobile.core.domain.tool.RemindersListTool
import com.aura.mobile.core.domain.tool.ToolRegistry
import com.aura.mobile.core.domain.tool.WebFetchTool
import com.aura.mobile.core.domain.tool.WebSearchTool
import com.aura.mobile.files.SafDocumentImporter
import com.aura.mobile.scheduler.NotificationHelper
import com.aura.mobile.scheduler.WorkManagerReminderScheduler
import com.aura.mobile.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(private val appContext: Context) {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database = AuraDatabase.create(appContext)
    val preferences = AuraPreferences(appContext)

    val taskRepository = RoomTaskRepository(database.taskDao())
    val conversationRepository = RoomConversationRepository(database.conversationDao())
    val memoryRepository = RoomMemoryRepository(database.memoryDao())
    val noteRepository = RoomNoteRepository(database.noteDao())
    val reminderRepository = RoomReminderRepository(database.reminderDao())
    val documentRepository = RoomDocumentRepository(database.documentDao())
    val auditRepository = RoomAuditRepository(database.auditDao())

    val reminderScheduler = WorkManagerReminderScheduler(appContext)
    val safDocumentImporter = SafDocumentImporter(appContext)
    val voiceController = VoiceController(appContext)
    val appLauncherBridge = AndroidAppLauncherBridge(appContext)
    val accessibilityBridge = AndroidAccessibilityBridge(appContext)
    val webClientBridge = AndroidWebClientBridge()

    fun enqueueBackgroundSkill(skillName: String, target: String = "") {
        com.aura.mobile.scheduler.AgentTaskWorker.enqueueSkill(appContext, skillName, target)
    }

    fun enqueueBackgroundTask(taskId: String) {
        com.aura.mobile.scheduler.AgentTaskWorker.enqueueTask(appContext, taskId)
    }

    val policyEngine = PolicyEngine()
    val modelProvider: ModelProvider = SwitchableModelProvider(
        builtinProvider = LocalHeuristicModelProvider(),
        gemmaProvider = MediaPipeGemmaProvider(appContext),
        liteRtLmProvider = LiteRtLmModelProvider(appContext)
    )

    val skillRegistry = SkillRegistry()
    val toolRegistry = ToolRegistry().apply {
        registerAll(
            NotesCreateTool(noteRepository),
            NotesSearchTool(noteRepository),
            NotesGetTool(noteRepository),
            NotesUpdateTool(noteRepository),
            NotesDeleteTool(noteRepository),
            RemindersCreateTool(reminderRepository, reminderScheduler),
            RemindersListTool(reminderRepository),
            RemindersCompleteTool(reminderRepository, reminderScheduler),
            RemindersCancelTool(reminderRepository, reminderScheduler),
            FilesListSelectedTool(documentRepository),
            FilesSearchTool(documentRepository, auditRepository),
            FilesExtractTextTool(documentRepository, auditRepository),
            FilesSummarizeTool(documentRepository, auditRepository),
            AppsListTool(appLauncherBridge),
            AppsLaunchTool(appLauncherBridge),
            IntentsOpenUrlTool(appLauncherBridge),
            IntentsMapsSearchTool(appLauncherBridge),
            IntentsCreateCalendarEventTool(appLauncherBridge),
            IntentsShareTextTool(appLauncherBridge),
            ScreenReadHierarchyTool(accessibilityBridge),
            ScreenTapTool(accessibilityBridge),
            ScreenClickTextTool(accessibilityBridge),
            WebSearchTool(webClientBridge, auditRepository),
            WebFetchTool(webClientBridge, auditRepository),
            SkillsListTool(skillRegistry)
        )
    }

    val skillRunner = SkillRunner(
        skillRegistry = skillRegistry,
        toolRegistry = toolRegistry,
        policyEngine = policyEngine,
        taskRepository = taskRepository,
        memoryRepository = memoryRepository,
        auditRepository = auditRepository
    ).also { runner ->
        toolRegistry.register(SkillsRunTool(runner))
    }

    val agentRuntime = AgentRuntime(
        modelProvider = modelProvider,
        toolRegistry = toolRegistry,
        policyEngine = policyEngine,
        taskRepository = taskRepository,
        conversationRepository = conversationRepository,
        memoryRepository = memoryRepository,
        auditRepository = auditRepository
    )

    init {
        NotificationHelper.ensureChannels(appContext)
        reconcileOnStartup()
    }

    private fun reconcileOnStartup() {
        // Keep PolicyEngine continuously synchronized with DataStore preferences
        appScope.launch {
            preferences.settingsFlow.collect { settings ->
                val effectiveCapabilities = if (settings.onlineToolsEnabled) {
                    settings.grantedCapabilities + Capability.WEB_ACCESS
                } else {
                    settings.grantedCapabilities - Capability.WEB_ACCESS
                }
                policyEngine.updateConfig(
                    SecurityPolicyConfig(
                        grantedCapabilities = effectiveCapabilities,
                        requireApprovalForReversibleWrites = settings.requireApprovalForReversibleWrites
                    )
                )
                agentRuntime.setCustomSystemPrompt(
                    if (settings.customSystemPromptEnabled) settings.customSystemPrompt else null
                )
            }
        }

        appScope.launch {
            val settings = preferences.settingsFlow.first()

            // Load previously imported custom skills
            safDocumentImporter.loadSavedSkills().forEach { skill ->
                skillRegistry.registerCustomSkill(skill)
            }

            // Load previously imported Gemma model if present
            if (!settings.activeModelPath.isNullOrBlank()) {
                runCatching {
                    modelProvider.load(
                        ModelConfig(
                            id = "imported-gemma",
                            displayName = settings.activeModelName,
                            filePath = settings.activeModelPath,
                            expectedSha256 = settings.activeModelSha256,
                            format = "mediapipe-task"
                        )
                    )
                    auditRepository.log(null, "MODEL_LOADED", "Loaded ${settings.activeModelName}")
                }.onFailure { err ->
                    auditRepository.log(null, "MODEL_LOAD_FAILED", "Failed to load ${settings.activeModelName}: ${err.message}")
                }
            }

            // Reconcile any tasks interrupted mid-run by process death
            val unfinished = taskRepository.getUnfinishedTasks()
            unfinished.filter { it.status == TaskStatus.RUNNING }
                .forEach { task ->
                    taskRepository.updateTaskStatus(
                        taskId = task.id,
                        status = TaskStatus.PAUSED,
                        error = "Interrupted by process termination; tap Resume to continue."
                    )
                    auditRepository.log(task.id, "TASK_RECOVERED", "Marked interrupted task as PAUSED on launch.")
                }
            unfinished.filter { it.status == TaskStatus.QUEUED }
                .forEach { task ->
                    enqueueBackgroundTask(task.id)
                }

            // Re-ensure scheduled reminders are registered with WorkManager
            reminderRepository.getScheduledReminders().forEach { reminder ->
                reminderScheduler.scheduleReminder(reminder)
            }
        }
    }
}
