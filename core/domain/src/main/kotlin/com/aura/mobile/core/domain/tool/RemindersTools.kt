package com.aura.mobile.core.domain.tool

import com.aura.mobile.core.domain.agent.DateTimeParser
import com.aura.mobile.core.domain.agent.ReminderRepository
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.ToolResult
import com.aura.mobile.core.domain.security.Capability
import com.aura.mobile.core.domain.security.RiskTier
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

interface ReminderScheduler {
    fun scheduleReminder(reminder: ReminderItem)
    fun cancelReminder(reminderId: String)
}

class RemindersCreateTool(
    private val reminderRepository: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "reminders.create",
        version = "1.0",
        description = "Create a local reminder and schedule background notification delivery",
        inputSchema = ToolInputSchema(
            required = listOf("title", "due_at"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Reminder title"),
                "due_at" to ToolSchemaProperty(JsonFieldType.STRING, "Due date/time (ISO-8601 or natural expression)", format = "date-time"),
                "notes" to ToolSchemaProperty(JsonFieldType.STRING, "Optional notes")
            )
        ),
        requiredCapabilities = listOf(Capability.REMINDERS_CREATE),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val title = arguments["title"]!!.jsonPrimitive.content.trim()
        val dueAtRaw = arguments["due_at"]!!.jsonPrimitive.content.trim()
        val notes = arguments["notes"]?.jsonPrimitive?.content.orEmpty()

        val dueInstant = DateTimeParser.parse(dueAtRaw)
            ?: return ToolResult(
                success = false,
                errorCode = "INVALID_DATETIME",
                userMessage = "Could not parse reminder date/time: \"$dueAtRaw\"."
            )

        val created = reminderRepository.createReminder(title = title, dueAt = dueInstant, notes = notes)
        scheduler.scheduleReminder(created)

        val local = dueInstant.toLocalDateTime(TimeZone.currentSystemDefault())
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(created),
            userMessage = "Scheduled reminder \"${created.title}\" for ${local.date} ${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}."
        )
    }
}

class RemindersListTool(
    private val reminderRepository: ReminderRepository,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "reminders.list",
        version = "1.0",
        description = "List reminders",
        inputSchema = ToolInputSchema(
            required = emptyList(),
            properties = mapOf(
                "includeCompleted" to ToolSchemaProperty(JsonFieldType.BOOLEAN, "Whether to include completed reminders")
            )
        ),
        requiredCapabilities = listOf(Capability.REMINDERS_READ),
        riskTier = RiskTier.READ_ONLY
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val includeCompleted = arguments["includeCompleted"]?.jsonPrimitive?.booleanOrNull ?: false
        val items = reminderRepository.listReminders(includeCompleted)
        val msg = if (items.isEmpty()) {
            "You have no ${if (includeCompleted) "" else "active "}reminders."
        } else {
            "Reminders (${items.size}):\n" + items.joinToString("\n") { item ->
                val local = item.dueAt.toLocalDateTime(TimeZone.currentSystemDefault())
                "• [${item.status.name}] ${item.title} (${local.date} ${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')})"
            }
        }
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(items),
            userMessage = msg
        )
    }
}

class RemindersCompleteTool(
    private val reminderRepository: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "reminders.complete",
        version = "1.0",
        description = "Mark a reminder as completed",
        inputSchema = ToolInputSchema(
            required = listOf("title"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Reminder ID or title")
            )
        ),
        requiredCapabilities = listOf(Capability.REMINDERS_COMPLETE),
        riskTier = RiskTier.REVERSIBLE_WRITE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val idOrTitle = arguments["title"]!!.jsonPrimitive.content
        val updated = reminderRepository.updateReminderStatus(idOrTitle, ReminderStatus.COMPLETED)
            ?: return ToolResult(success = false, errorCode = "NOT_FOUND", userMessage = "No reminder found matching \"$idOrTitle\".")
        scheduler.cancelReminder(updated.id)
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(updated),
            userMessage = "Completed reminder \"${updated.title}\"."
        )
    }
}

class RemindersCancelTool(
    private val reminderRepository: ReminderRepository,
    private val scheduler: ReminderScheduler,
    private val json: Json = Json
) : AuraTool {
    override val definition = ToolDefinition(
        name = "reminders.cancel",
        version = "1.0",
        description = "Cancel a scheduled reminder (requires confirmation)",
        inputSchema = ToolInputSchema(
            required = listOf("title"),
            properties = mapOf(
                "title" to ToolSchemaProperty(JsonFieldType.STRING, "Reminder ID or title")
            )
        ),
        requiredCapabilities = listOf(Capability.REMINDERS_CANCEL),
        riskTier = RiskTier.DESTRUCTIVE
    )

    override suspend fun execute(arguments: JsonObject, context: ToolExecutionContext): ToolResult {
        val idOrTitle = arguments["title"]!!.jsonPrimitive.content
        val updated = reminderRepository.updateReminderStatus(idOrTitle, ReminderStatus.CANCELLED)
            ?: return ToolResult(success = false, errorCode = "NOT_FOUND", userMessage = "No reminder found matching \"$idOrTitle\".")
        scheduler.cancelReminder(updated.id)
        return ToolResult(
            success = true,
            outputJson = json.encodeToString(updated),
            userMessage = "Cancelled reminder \"${updated.title}\"."
        )
    }
}
