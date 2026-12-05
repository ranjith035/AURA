package com.aura.mobile.core.domain.skills

import com.aura.mobile.core.domain.agent.AuditRepository
import com.aura.mobile.core.domain.agent.DateTimeParser
import com.aura.mobile.core.domain.agent.MemoryRepository
import com.aura.mobile.core.domain.agent.TaskRepository
import com.aura.mobile.core.domain.model.AgentTask
import com.aura.mobile.core.domain.model.ApprovalRequest
import com.aura.mobile.core.domain.model.SkillDefinition
import com.aura.mobile.core.domain.model.SkillStep
import com.aura.mobile.core.domain.model.StepType
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.model.TaskStep
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.PolicyDecision
import com.aura.mobile.core.domain.security.PolicyEngine
import com.aura.mobile.core.domain.security.RiskTier
import com.aura.mobile.core.domain.tool.AuraTool
import com.aura.mobile.core.domain.tool.JsonFieldType
import com.aura.mobile.core.domain.tool.ToolDefinition
import com.aura.mobile.core.domain.tool.ToolExecutionContext
import com.aura.mobile.core.domain.tool.ToolInputSchema
import com.aura.mobile.core.domain.tool.ToolRegistry
import com.aura.mobile.core.domain.tool.ToolSchemaProperty
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.time.Duration.Companion.hours

class SkillRegistry {
    val builtInSkills: List<SkillDefinition> = listOf(
        SkillDefinition(
            name = "document-expiry-reminder",
            version = 1,
            description = "Inspect a selected document, extract an expiry/due date, and propose a reminder.",
            requiredPermissions = listOf("files.read_selected", "reminders.create"),
            steps = listOf(
                SkillStep("files.list_selected", "Find selected documents"),
                SkillStep("files.extract_text", "Extract document text safely"),
                SkillStep("agent.extract_date", "Detect expiry or due date"),
                SkillStep("reminders.create", "Propose reminder (requires confirmation)")
            ),
            requireConfirmationBeforeWrite = true
        ),
        SkillDefinition(
            name = "morning-briefing",
            version = 1,
            description = "Gather active reminders, recent notes, and pinned memories into an executive briefing.",
            requiredPermissions = listOf("reminders.read", "notes.read", "memory.read", "notes.write"),
            steps = listOf(
                SkillStep("reminders.list", "Collect active reminders"),
                SkillStep("notes.search", "Collect recent notes"),
                SkillStep("memory.read", "Load pinned context"),
                SkillStep("notes.create", "Save briefing summary note")
            ),
            requireConfirmationBeforeWrite = false
        ),
        SkillDefinition(
            name = "app-screen-inspector",
            version = 1,
            description = "Optionally launch an app, inspect its live UI hierarchy & (x, y) coordinates, and summarize.",
            requiredPermissions = listOf("apps.launch", "accessibility.read"),
            steps = listOf(
                SkillStep("apps.launch", "Launch target app (if specified)"),
                SkillStep("screen.read_hierarchy", "Capture UI tree and coordinates")
            ),
            requireConfirmationBeforeWrite = false
        )
    )

    private val _customSkills = MutableStateFlow<List<SkillDefinition>>(emptyList())
    val customSkills: StateFlow<List<SkillDefinition>> = _customSkills.asStateFlow()

    val allSkills: List<SkillDefinition>
        get() = builtInSkills + _customSkills.value

    fun registerCustomSkill(skill: SkillDefinition) {
        _customSkills.value = _customSkills.value.filterNot { it.name.equals(skill.name, ignoreCase = true) } + skill
    }

    fun removeCustomSkill(name: String) {
        _customSkills.value = _customSkills.value.filterNot { it.name.equals(name, ignoreCase = true) }
    }

    fun isBuiltIn(name: String): Boolean =
        builtInSkills.any { it.name.equals(name, ignoreCase = true) }

    fun get(name: String): SkillDefinition? =
        allSkills.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

object SkillParser {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses either a JSON SkillDefinition or a SKILL.md file with YAML frontmatter.
     * Supports `name:`, `version:`, `description:`, and `- tool: <name> | args: {...}` lines.
     */
    fun parse(rawText: String, fallbackName: String = "custom-skill"): SkillDefinition {
        val trimmed = rawText.trim()
        if (trimmed.startsWith("{")) {
            return json.decodeFromString<SkillDefinition>(trimmed)
        }

        val lines = trimmed.lines()
        var name = fallbackName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9_-]"), "-")
        var version = 1
        var description = "Custom imported skill"
        val steps = mutableListOf<SkillStep>()

        for (line in lines) {
            val l = line.trim()
            when {
                l.startsWith("name:", ignoreCase = true) ->
                    name = l.substringAfter(":").trim().trim('"', '\'')
                l.startsWith("version:", ignoreCase = true) ->
                    version = l.substringAfter(":").trim().toIntOrNull() ?: 1
                l.startsWith("description:", ignoreCase = true) ->
                    description = l.substringAfter(":").trim().trim('"', '\'')
                l.startsWith("- tool:", ignoreCase = true) || l.startsWith("tool:", ignoreCase = true) -> {
                    val body = l.substringAfter(":").trim()
                    val toolName = body.substringBefore("|").trim()
                    val args = if ("args:" in body) {
                        body.substringAfter("args:").trim()
                    } else {
                        "{}"
                    }
                    if (toolName.isNotBlank()) {
                        steps.add(SkillStep(tool = toolName, argumentsJson = args))
                    }
                }
            }
        }

        require(steps.isNotEmpty()) {
            "Skill must define at least one '- tool: <tool_name>' step or valid SkillDefinition JSON."
        }

        return SkillDefinition(
            name = name.ifBlank { "custom-skill" },
            version = version,
            description = description,
            requiredPermissions = emptyList(),
            steps = steps,
            requireConfirmationBeforeWrite = true
        )
    }
}

sealed class SkillRunOutcome {
    data class Succeeded(val task: AgentTask, val summary: String) : SkillRunOutcome()
    data class AwaitingApproval(val task: AgentTask, val approval: ApprovalRequest) : SkillRunOutcome()
    data class Failed(val task: AgentTask, val reason: String) : SkillRunOutcome()
}

class SkillRunner(
    private val skillRegistry: SkillRegistry,
    private val toolRegistry: ToolRegistry,
    private val policyEngine: PolicyEngine,
    private val taskRepository: TaskRepository,
    private val memoryRepository: MemoryRepository,
    private val auditRepository: AuditRepository
) {
    suspend fun runSkill(
        conversationId: String,
        skillName: String,
        targetParam: String = ""
    ): SkillRunOutcome {
        val skill = skillRegistry.get(skillName)
            ?: return run {
                val now = Clock.System.now()
                val task = AgentTask(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    userRequest = "Skill: $skillName",
                    status = TaskStatus.FAILED,
                    createdAt = now,
                    updatedAt = now,
                    errorMessage = "Unknown skill '$skillName'."
                )
                taskRepository.upsertTask(task)
                SkillRunOutcome.Failed(task, "Unknown skill '$skillName'.")
            }

        val now = Clock.System.now()
        val taskId = UUID.randomUUID().toString()
        var task = AgentTask(
            id = taskId,
            conversationId = conversationId,
            userRequest = "Skill: ${skill.name}" + if (targetParam.isNotBlank()) " ($targetParam)" else "",
            status = TaskStatus.RUNNING,
            createdAt = now,
            updatedAt = now
        )
        taskRepository.upsertTask(task)
        auditRepository.log(taskId, "SKILL_STARTED", "Running skill '${skill.name}' v${skill.version}")

        return when (skill.name) {
            "document-expiry-reminder" -> runDocumentExpirySkill(task, targetParam)
            "morning-briefing" -> runMorningBriefingSkill(task)
            "app-screen-inspector" -> runAppScreenInspectorSkill(task, targetParam)
            else -> runCustomSkill(task, skill, targetParam)
        }
    }

    private suspend fun runCustomSkill(
        initialTask: AgentTask,
        skill: SkillDefinition,
        targetParam: String
    ): SkillRunOutcome {
        var task = initialTask
        task = recordStep(task, StepType.PLAN, "Skill: ${skill.name}", skill.description)

        val outputs = mutableListOf<String>()
        for (step in skill.steps) {
            val resolvedArgs = step.argumentsJson.replace("{{target}}", targetParam)
            val result = executeStepTool(task, step.tool, resolvedArgs)
            task = recordStep(
                task,
                if (result.success) StepType.TOOL_RESULT else StepType.ERROR,
                step.tool,
                result.userMessage,
                toolInc = 1
            )
            if (!result.success) {
                return failSkill(task, "Step '${step.tool}' failed: ${result.userMessage}")
            }
            outputs.add("${step.tool}: ${result.userMessage}")
        }

        val summary = outputs.joinToString("\n\n").ifBlank { "Skill '${skill.name}' completed." }
        val succeeded = task.copy(
            status = TaskStatus.SUCCEEDED,
            updatedAt = Clock.System.now(),
            summary = summary
        )
        taskRepository.upsertTask(succeeded)
        auditRepository.log(task.id, "SKILL_SUCCEEDED", "Completed custom skill '${skill.name}'")
        return SkillRunOutcome.Succeeded(succeeded, summary)
    }

    private suspend fun runDocumentExpirySkill(initialTask: AgentTask, targetDoc: String): SkillRunOutcome {
        var task = initialTask
        task = recordStep(task, StepType.PLAN, "Skill: document-expiry-reminder", "Inspecting selected documents for expiry dates.")

        val listResult = executeStepTool(task, "files.list_selected", "{}")
        task = recordStep(task, StepType.TOOL_RESULT, "files.list_selected", listResult.userMessage, toolInc = 1)
        if (!listResult.success) return failSkill(task, listResult.userMessage)

        val docName = targetDoc.trim().ifBlank {
            listResult.userMessage.lines()
                .firstOrNull { it.trim().startsWith("•") }
                ?.substringAfter("• ")
                ?.substringBefore(" (")
                ?.trim()
                .orEmpty()
        }

        if (docName.isBlank()) {
            return failSkill(task, "No selected documents found. Select a PDF or text file in Tasks -> Documents first.")
        }

        val extractArgs = buildJsonObject { put("name", docName) }.toString()
        val extractResult = executeStepTool(task, "files.extract_text", extractArgs)
        task = recordStep(task, StepType.TOOL_RESULT, "files.extract_text", "Extracted text from '$docName'.", toolInc = 1)
        if (!extractResult.success) return failSkill(task, extractResult.userMessage)

        val detectedDate = extractCandidateDate(extractResult.userMessage)
            ?: (Clock.System.now() + 24.hours)

        val reminderTitle = "Review expiry for $docName"
        val reminderArgs = buildJsonObject {
            put("title", reminderTitle)
            put("due_at", detectedDate.toString())
            put("notes", "Extracted by AURA document-expiry-reminder skill.")
        }.toString()

        val approval = ApprovalRequest(
            id = UUID.randomUUID().toString(),
            taskId = task.id,
            toolCallId = UUID.randomUUID().toString(),
            toolName = "reminders.create",
            argumentsJson = reminderArgs,
            reason = "Confirm extracted date ($detectedDate) before scheduling reminder for '$docName'.",
            riskTier = RiskTier.REVERSIBLE_WRITE.label,
            createdAt = Clock.System.now()
        )
        taskRepository.createApprovalRequest(approval)
        task = recordStep(
            task,
            StepType.APPROVAL_REQUEST,
            "Confirm reminder date",
            approval.reason
        )
        val paused = task.copy(status = TaskStatus.AWAITING_APPROVAL, updatedAt = Clock.System.now())
        taskRepository.upsertTask(paused)
        auditRepository.log(task.id, "SKILL_AWAITING_APPROVAL", "Proposed reminder for $docName at $detectedDate")
        return SkillRunOutcome.AwaitingApproval(paused, approval)
    }

    private suspend fun runMorningBriefingSkill(initialTask: AgentTask): SkillRunOutcome {
        var task = initialTask
        task = recordStep(task, StepType.PLAN, "Skill: morning-briefing", "Collecting reminders, notes, and pinned memories.")

        val remResult = executeStepTool(task, "reminders.list", """{"includeCompleted":false}""")
        task = recordStep(task, StepType.TOOL_RESULT, "reminders.list", remResult.userMessage, toolInc = 1)

        val notesResult = executeStepTool(task, "notes.search", """{"query":""}""")
        task = recordStep(task, StepType.TOOL_RESULT, "notes.search", notesResult.userMessage, toolInc = 1)

        val memories = memoryRepository.searchRelevantMemories("", limit = 5)
        val memSummary = if (memories.isEmpty()) "No saved memories." else memories.joinToString("\n") { "• ${it.content}" }

        val briefingBody = buildString {
            appendLine("=== AURA Executive Briefing ===")
            appendLine()
            appendLine("Active Reminders:")
            appendLine(remResult.userMessage)
            appendLine()
            appendLine("Recent Notes:")
            appendLine(notesResult.userMessage)
            appendLine()
            appendLine("Pinned / Key Memories:")
            appendLine(memSummary)
        }.trim()

        val createArgs = buildJsonObject {
            put("title", "AURA Briefing")
            put("body", briefingBody)
        }.toString()
        val noteResult = executeStepTool(task, "notes.create", createArgs)
        task = recordStep(task, StepType.TOOL_RESULT, "notes.create", noteResult.userMessage, toolInc = 1)

        val succeeded = task.copy(
            status = TaskStatus.SUCCEEDED,
            updatedAt = Clock.System.now(),
            summary = briefingBody
        )
        taskRepository.upsertTask(succeeded)
        auditRepository.log(task.id, "SKILL_SUCCEEDED", "Completed morning-briefing")
        return SkillRunOutcome.Succeeded(succeeded, briefingBody)
    }

    private suspend fun runAppScreenInspectorSkill(initialTask: AgentTask, targetApp: String): SkillRunOutcome {
        var task = initialTask
        task = recordStep(task, StepType.PLAN, "Skill: app-screen-inspector", "Inspecting active screen UI hierarchy.")

        if (targetApp.isNotBlank()) {
            val launchArgs = buildJsonObject { put("app", targetApp) }.toString()
            val launchRes = executeStepTool(task, "apps.launch", launchArgs)
            task = recordStep(task, StepType.TOOL_RESULT, "apps.launch", launchRes.userMessage, toolInc = 1)
            if (!launchRes.success) return failSkill(task, launchRes.userMessage)
        }

        val screenRes = executeStepTool(task, "screen.read_hierarchy", "{}")
        task = recordStep(
            task,
            if (screenRes.success) StepType.TOOL_RESULT else StepType.ERROR,
            "screen.read_hierarchy",
            screenRes.userMessage,
            toolInc = 1
        )
        if (!screenRes.success) return failSkill(task, screenRes.userMessage)

        val succeeded = task.copy(
            status = TaskStatus.SUCCEEDED,
            updatedAt = Clock.System.now(),
            summary = screenRes.userMessage
        )
        taskRepository.upsertTask(succeeded)
        auditRepository.log(task.id, "SKILL_SUCCEEDED", "Completed app-screen-inspector")
        return SkillRunOutcome.Succeeded(succeeded, screenRes.userMessage)
    }

    private suspend fun executeStepTool(task: AgentTask, toolName: String, argsJson: String): ToolResult {
        val (def, _) = toolRegistry.validate(toolName, argsJson)
        if (def != null) {
            val decision = policyEngine.evaluate(def)
            if (decision is PolicyDecision.Deny) {
                return ToolResult(false, errorCode = "POLICY_DENIED", userMessage = decision.reason)
            }
        }
        return toolRegistry.execute(
            toolName = toolName,
            argumentsJson = argsJson,
            context = ToolExecutionContext(
                taskId = task.id,
                stepIndex = task.currentStep + 1,
                idempotencyKey = "${task.id}:skill:${task.currentStep + 1}:$toolName"
            )
        )
    }

    private suspend fun recordStep(
        task: AgentTask,
        type: StepType,
        title: String,
        detail: String,
        toolInc: Int = 0
    ): AgentTask {
        val nextStep = task.currentStep + 1
        val now = Clock.System.now()
        taskRepository.addStep(
            TaskStep(
                id = UUID.randomUUID().toString(),
                taskId = task.id,
                stepIndex = nextStep,
                type = type,
                title = title,
                detail = detail,
                timestamp = now
            )
        )
        val updated = task.copy(
            currentStep = nextStep,
            toolCallCount = task.toolCallCount + toolInc,
            updatedAt = now
        )
        taskRepository.upsertTask(updated)
        return updated
    }

    private suspend fun failSkill(task: AgentTask, reason: String): SkillRunOutcome {
        val failed = recordStep(task, StepType.ERROR, "Skill failed", reason).copy(
            status = TaskStatus.FAILED,
            errorMessage = reason
        )
        taskRepository.upsertTask(failed)
        auditRepository.log(task.id, "SKILL_FAILED", reason)
        return SkillRunOutcome.Failed(failed, reason)
    }

    private fun extractCandidateDate(text: String): Instant? {
        val isoDateRegex = Regex("""\b(20\d{2}-\d{2}-\d{2})\b""")
        isoDateRegex.find(text)?.groupValues?.getOrNull(1)?.let { dateStr ->
            runCatching {
                val date = LocalDate.parse(dateStr)
                return date.atTime(LocalTime(9, 0)).toInstant(TimeZone.currentSystemDefault())
            }
        }
        return DateTimeParser.parse(text)
    }
}

class SkillsListTool(
    private val skillRegistry: SkillRegistry,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "skills.list",
        version = "1.0",
        description = "List available declarative multi-step skills",
        inputSchema = ToolInputSchema(),
        requiredCapabilities = listOf(Capability.NOTES_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val skills = skillRegistry.allSkills
        val msg = "Available Skills (${skills.size}):\n" + skills.joinToString("\n") {
            "• ${it.name} (v${it.version}): ${it.description}"
        }
        return ToolResult(success = true, outputJson = json.encodeToString(skills), userMessage = msg)
    }
}

class SkillsRunTool(
    private val skillRunner: SkillRunner
) : AuraTool {
    override val definition = ToolDefinition(
        name = "skills.run",
        version = "1.0",
        description = "Run a built-in declarative skill (document-expiry-reminder, morning-briefing, app-screen-inspector)",
        inputSchema = ToolInputSchema(
            required = listOf("skill"),
            properties = mapOf(
                "skill" to ToolSchemaProperty(JsonFieldType.STRING, "Skill name"),
                "target" to ToolSchemaProperty(JsonFieldType.STRING, "Optional document or app name")
            )
        ),
        requiredCapabilities = listOf(Capability.NOTES_READ),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val skill = arguments["skill"]!!.jsonPrimitive.content.trim()
        val target = arguments["target"]?.jsonPrimitive?.content.orEmpty()
        return when (val outcome = skillRunner.runSkill("default-conversation", skill, target)) {
            is SkillRunOutcome.Succeeded -> ToolResult(success = true, userMessage = outcome.summary)
            is SkillRunOutcome.AwaitingApproval -> ToolResult(
                success = true,
                userMessage = "Skill '$skill' paused for your confirmation: ${outcome.approval.reason}"
            )
            is SkillRunOutcome.Failed -> ToolResult(success = false, errorCode = "SKILL_FAILED", userMessage = outcome.reason)
        }
    }
}
