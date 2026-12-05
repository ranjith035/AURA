package com.aura.mobile.core.domain

import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.security.PolicyEngine
import com.aura.mobile.core.domain.skills.SkillParser
import com.aura.mobile.core.domain.skills.SkillRegistry
import com.aura.mobile.core.domain.skills.SkillRunOutcome
import com.aura.mobile.core.domain.skills.SkillRunner
import com.aura.mobile.core.domain.tool.FilesExtractTextTool
import com.aura.mobile.core.domain.tool.FilesListSelectedTool
import com.aura.mobile.core.domain.tool.NotesCreateTool
import com.aura.mobile.core.domain.tool.NotesSearchTool
import com.aura.mobile.core.domain.tool.RemindersCreateTool
import com.aura.mobile.core.domain.tool.RemindersListTool
import com.aura.mobile.core.domain.tool.ToolRegistry
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SkillRunnerTest {

    private lateinit var taskRepo: FakeTaskRepository
    private lateinit var noteRepo: FakeNoteRepository
    private lateinit var reminderRepo: FakeReminderRepository
    private lateinit var docRepo: FakeDocumentRepository
    private lateinit var skillRunner: SkillRunner

    @Before
    fun setup() {
        taskRepo = FakeTaskRepository()
        noteRepo = FakeNoteRepository()
        reminderRepo = FakeReminderRepository()
        docRepo = FakeDocumentRepository()
        val auditRepo = FakeAuditRepository()
        val policyEngine = PolicyEngine()
        val toolRegistry = ToolRegistry().apply {
            registerAll(
                NotesCreateTool(noteRepo),
                NotesSearchTool(noteRepo),
                RemindersCreateTool(reminderRepo, FakeReminderScheduler()),
                RemindersListTool(reminderRepo),
                FilesListSelectedTool(docRepo),
                FilesExtractTextTool(docRepo, auditRepo)
            )
        }
        skillRunner = SkillRunner(
            skillRegistry = SkillRegistry(),
            toolRegistry = toolRegistry,
            policyEngine = policyEngine,
            taskRepository = taskRepo,
            memoryRepository = FakeMemoryRepository(),
            auditRepository = auditRepo
        )
    }

    @Test
    fun `document-expiry-reminder extracts date and pauses for confirmation`() = runTest {
        docRepo.addDocument(
            SelectedDocument(
                id = "doc-1",
                uri = "content://doc/1",
                displayName = "Passport_Renewal.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1024L,
                extractedText = "Document expires on 2026-12-31. Please renew before due date.",
                addedAt = Clock.System.now()
            )
        )

        val outcome = skillRunner.runSkill("c1", "document-expiry-reminder")
        assertTrue(outcome is SkillRunOutcome.AwaitingApproval)
        val approval = (outcome as SkillRunOutcome.AwaitingApproval).approval
        assertEquals("reminders.create", approval.toolName)
        assertTrue(approval.argumentsJson.contains("2026-12-31"))
        assertEquals(TaskStatus.AWAITING_APPROVAL, outcome.task.status)
    }

    @Test
    fun `morning-briefing gathers reminders and notes and saves briefing note`() = runTest {
        noteRepo.createNote("Q4 Plan", "Finalize benchmarks")
        val outcome = skillRunner.runSkill("c1", "morning-briefing")

        assertTrue(outcome is SkillRunOutcome.Succeeded)
        val succeeded = outcome as SkillRunOutcome.Succeeded
        assertEquals(TaskStatus.SUCCEEDED, succeeded.task.status)
        assertTrue(succeeded.summary.contains("Q4 Plan"))
        assertTrue(noteRepo.notes.any { it.title == "AURA Briefing" })
    }

    @Test
    fun `parses SKILL md and executes custom multi-step skill`() = runTest {
        val skillMd = """
            ---
            name: quick-note-and-list
            version: 2
            description: Save a note and list reminders
            ---
            - tool: notes.create | args: {"title":"Custom","body":"{{target}}"}
            - tool: reminders.list | args: {"includeCompleted":false}
        """.trimIndent()

        val parsed = SkillParser.parse(skillMd)
        assertEquals("quick-note-and-list", parsed.name)
        assertEquals(2, parsed.version)
        assertEquals(2, parsed.steps.size)

        val customRegistry = SkillRegistry().apply { registerCustomSkill(parsed) }
        val runner = SkillRunner(
            skillRegistry = customRegistry,
            toolRegistry = ToolRegistry().apply {
                registerAll(
                    NotesCreateTool(noteRepo),
                    RemindersListTool(reminderRepo)
                )
            },
            policyEngine = PolicyEngine(),
            taskRepository = taskRepo,
            memoryRepository = FakeMemoryRepository(),
            auditRepository = FakeAuditRepository()
        )

        val outcome = runner.runSkill("c1", "quick-note-and-list", "Demo body")
        assertTrue(outcome is SkillRunOutcome.Succeeded)
        assertTrue(noteRepo.notes.any { it.body == "Demo body" })
    }
}
