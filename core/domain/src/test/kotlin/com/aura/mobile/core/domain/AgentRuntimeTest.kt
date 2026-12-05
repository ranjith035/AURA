package com.aura.mobile.core.domain

import com.aura.mobile.core.domain.agent.AgentRunEvent
import com.aura.mobile.core.domain.agent.AgentRuntime
import com.aura.mobile.core.domain.inference.LocalHeuristicModelProvider
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.PolicyEngine
import com.aura.mobile.core.domain.security.SecurityPolicyConfig
import com.aura.mobile.core.domain.tool.FilesListSelectedTool
import com.aura.mobile.core.domain.tool.FilesSearchTool
import com.aura.mobile.core.domain.tool.NotesCreateTool
import com.aura.mobile.core.domain.tool.NotesDeleteTool
import com.aura.mobile.core.domain.tool.NotesSearchTool
import com.aura.mobile.core.domain.tool.RemindersCreateTool
import com.aura.mobile.core.domain.tool.RemindersListTool
import com.aura.mobile.core.domain.tool.ToolExecutionContext
import com.aura.mobile.core.domain.tool.ToolRegistry
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AgentRuntimeTest {

    private lateinit var taskRepo: FakeTaskRepository
    private lateinit var noteRepo: FakeNoteRepository
    private lateinit var reminderRepo: FakeReminderRepository
    private lateinit var scheduler: FakeReminderScheduler
    private lateinit var docRepo: FakeDocumentRepository
    private lateinit var auditRepo: FakeAuditRepository
    private lateinit var policyEngine: PolicyEngine
    private lateinit var toolRegistry: ToolRegistry
    private lateinit var runtime: AgentRuntime

    @Before
    fun setup() {
        taskRepo = FakeTaskRepository()
        noteRepo = FakeNoteRepository()
        reminderRepo = FakeReminderRepository()
        scheduler = FakeReminderScheduler()
        docRepo = FakeDocumentRepository()
        auditRepo = FakeAuditRepository()
        policyEngine = PolicyEngine()
        toolRegistry = ToolRegistry().apply {
            registerAll(
                NotesCreateTool(noteRepo),
                NotesSearchTool(noteRepo),
                NotesDeleteTool(noteRepo),
                RemindersCreateTool(reminderRepo, scheduler),
                RemindersListTool(reminderRepo),
                FilesListSelectedTool(docRepo),
                FilesSearchTool(docRepo, auditRepo)
            )
        }
        runtime = AgentRuntime(
            modelProvider = LocalHeuristicModelProvider(tokenDelayMs = 0L),
            toolRegistry = toolRegistry,
            policyEngine = policyEngine,
            taskRepository = taskRepo,
            conversationRepository = FakeConversationRepository(),
            memoryRepository = FakeMemoryRepository(),
            auditRepository = auditRepo
        )
    }

    @Test
    fun `creates note end to end and records steps`() = runTest {
        val events = runtime.executeNewRequest("c1", "Create a note: Buy AA batteries").toList()
        val completed = events.filterIsInstance<AgentRunEvent.Completed>().single()

        assertEquals(TaskStatus.SUCCEEDED, completed.task.status)
        assertEquals(1, noteRepo.notes.size)
        assertTrue(noteRepo.notes.first().body.contains("Buy AA batteries"))
    }

    @Test
    fun `creates reminder and schedules WorkManager job`() = runTest {
        val events = runtime.executeNewRequest("c1", "Remind me to stretch in 15 minutes").toList()
        val completed = events.filterIsInstance<AgentRunEvent.Completed>().single()

        assertEquals(TaskStatus.SUCCEEDED, completed.task.status)
        assertEquals(1, reminderRepo.reminders.size)
        assertEquals(1, scheduler.scheduledIds.size)
    }

    @Test
    fun `destructive note delete pauses for approval and runs only when approved`() = runTest {
        noteRepo.createNote("Secret Draft", "Temporary text")
        val events = runtime.executeNewRequest("c1", "Delete note Secret Draft").toList()
        val approvalEvent = events.filterIsInstance<AgentRunEvent.ApprovalRequired>().single()

        assertEquals("notes.delete", approvalEvent.request.toolName)
        assertEquals(1, noteRepo.notes.size) // Not deleted yet!

        val resumeEvents = runtime.resumeAfterApproval(approvalEvent.request.id, approved = true).toList()
        val completed = resumeEvents.filterIsInstance<AgentRunEvent.Completed>().single()

        assertEquals(TaskStatus.SUCCEEDED, completed.task.status)
        assertEquals(0, noteRepo.notes.size)
    }

    @Test
    fun `declining approval cancels task without deleting note`() = runTest {
        noteRepo.createNote("Keep Me", "Important")
        val events = runtime.executeNewRequest("c1", "Delete note Keep Me").toList()
        val approvalEvent = events.filterIsInstance<AgentRunEvent.ApprovalRequired>().single()

        val resumeEvents = runtime.resumeAfterApproval(approvalEvent.request.id, approved = false).toList()
        val completed = resumeEvents.filterIsInstance<AgentRunEvent.Completed>().single()

        assertEquals(TaskStatus.CANCELLED, completed.task.status)
        assertEquals(1, noteRepo.notes.size)
    }

    @Test
    fun `revoked capability blocks tool execution`() = runTest {
        policyEngine.updateConfig(
            SecurityPolicyConfig(grantedCapabilities = setOf(Capability.NOTES_READ))
        )
        val events = runtime.executeNewRequest("c1", "Create a note: Should fail").toList()
        val failed = events.filterIsInstance<AgentRunEvent.Failed>().single()

        assertEquals(TaskStatus.FAILED, failed.task.status)
        assertEquals(0, noteRepo.notes.size)
    }

    @Test
    fun `idempotency key prevents duplicate note creation on retry`() = runTest {
        val ctx = ToolExecutionContext(taskId = "t1", stepIndex = 1, idempotencyKey = "t1:step1:notes.create")
        val args = """{"title":"Meeting","body":"Sync at 10"}"""

        val first = toolRegistry.execute("notes.create", args, ctx)
        val second = toolRegistry.execute("notes.create", args, ctx)

        assertTrue(first.success)
        assertTrue(second.success)
        assertEquals(1, noteRepo.notes.size)
    }

    @Test
    fun `parses markdown fenced json from Gemma without leaking raw json`() = runTest {
        val fencedProvider = object : com.aura.mobile.core.domain.inference.ModelProvider {
            override val state = com.aura.mobile.core.domain.inference.ModelRuntimeState.READY
            override val activeConfig = null
            override suspend fun load(config: com.aura.mobile.core.domain.inference.ModelConfig) = Unit
            override fun unload() = Unit
            override suspend fun cancel() = Unit
            override fun capabilities() = com.aura.mobile.core.domain.inference.ModelCapabilities()
            override fun stream(request: com.aura.mobile.core.domain.inference.InferenceRequest) =
                kotlinx.coroutines.flow.flow {
                    emit(com.aura.mobile.core.domain.inference.InferenceEvent.Started)
                    val text = "```json\n{\"type\":\"final_answer\",\"answer\":\"Here is your clean reply.\"}\n```"
                    emit(com.aura.mobile.core.domain.inference.InferenceEvent.Token(text))
                    emit(
                        com.aura.mobile.core.domain.inference.InferenceEvent.Completed(
                            text,
                            com.aura.mobile.core.domain.inference.InferenceMetrics()
                        )
                    )
                }
        }
        val fencedRuntime = AgentRuntime(
            modelProvider = fencedProvider,
            toolRegistry = toolRegistry,
            policyEngine = policyEngine,
            taskRepository = taskRepo,
            conversationRepository = FakeConversationRepository(),
            memoryRepository = FakeMemoryRepository(),
            auditRepository = auditRepo
        )
        val events = fencedRuntime.executeNewRequest("c1", "Hi Gemma").toList()
        val completed = events.filterIsInstance<AgentRunEvent.Completed>().single()
        assertEquals("Here is your clean reply.", completed.answer)
    }

    @Test
    fun `persists TaskCheckpoint and resumes interrupted queued task cleanly`() = runTest {
        val queued = runtime.enqueueTask("c1", "Create a note: P0 background recovery")
        assertEquals(TaskStatus.QUEUED, queued.status)

        val resumeEvents = runtime.resumeTask(queued.id).toList()
        val completed = resumeEvents.filterIsInstance<AgentRunEvent.Completed>().single()

        assertEquals(TaskStatus.SUCCEEDED, completed.task.status)
        assertEquals(1, noteRepo.notes.size)
        assertTrue(completed.task.checkpointJson?.contains("notes.create") == true)
    }
}
