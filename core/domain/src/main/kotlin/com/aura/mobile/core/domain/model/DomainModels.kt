package com.aura.mobile.core.domain.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

@Serializable
enum class TaskStatus {
    DRAFT,
    AWAITING_APPROVAL,
    QUEUED,
    RUNNING,
    PAUSED,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    fun isTerminal(): Boolean = this == SUCCEEDED || this == FAILED || this == CANCELLED
}

@Serializable
data class AgentTask(
    val id: String,
    val conversationId: String,
    val userRequest: String,
    val status: TaskStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    val currentStep: Int = 0,
    val toolCallCount: Int = 0,
    val checkpointJson: String? = null,
    val summary: String? = null,
    val errorMessage: String? = null
)

@Serializable
enum class StepType {
    PLAN,
    TOOL_CALL,
    APPROVAL_REQUEST,
    APPROVAL_GRANTED,
    APPROVAL_DENIED,
    TOOL_RESULT,
    SUMMARY,
    ERROR
}

@Serializable
data class TaskStep(
    val id: String,
    val taskId: String,
    val stepIndex: Int,
    val type: StepType,
    val title: String,
    val detail: String,
    val timestamp: Instant
)

@Serializable
enum class ToolStatus {
    PENDING,
    AWAITING_APPROVAL,
    RUNNING,
    SUCCEEDED,
    FAILED,
    REJECTED
}

@Serializable
data class ToolCallRecord(
    val id: String,
    val taskId: String,
    val toolName: String,
    val argumentsJson: String,
    val idempotencyKey: String,
    val status: ToolStatus,
    val createdAt: Instant
)

@Serializable
data class ToolResult(
    val success: Boolean,
    val outputJson: String? = null,
    val errorCode: String? = null,
    val userMessage: String
)

@Serializable
enum class ApprovalDecision {
    PENDING,
    APPROVED,
    DENIED
}

@Serializable
data class ApprovalRequest(
    val id: String,
    val taskId: String,
    val toolCallId: String,
    val toolName: String,
    val argumentsJson: String,
    val reason: String,
    val riskTier: String,
    val decision: ApprovalDecision = ApprovalDecision.PENDING,
    val createdAt: Instant,
    val decidedAt: Instant? = null
)

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
    TOOL
}

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val createdAt: Instant,
    val updatedAt: Instant
)

@Serializable
data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val content: String,
    val timestamp: Instant,
    val taskId: String? = null,
    val isStreaming: Boolean = false,
    val imagePath: String? = null
)

@Serializable
enum class MemoryCategory {
    USER_FACT,
    PROJECT_CONTEXT,
    CONVERSATION_SUMMARY,
    TASK_HISTORY,
    PREFERENCE
}

@Serializable
data class MemoryItem(
    val id: String,
    val content: String,
    val category: MemoryCategory,
    val sourceType: String,
    val sourceId: String,
    val createdAt: Instant,
    val lastConfirmedAt: Instant,
    val confidence: Float = 1.0f,
    val userApproved: Boolean = true,
    val pinned: Boolean = false,
    val markedIncorrect: Boolean = false
)

@Serializable
data class NoteItem(
    val id: String,
    val title: String,
    val body: String,
    val tags: List<String> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant
)

@Serializable
enum class ReminderStatus {
    SCHEDULED,
    COMPLETED,
    CANCELLED,
    TRIGGERED
}

@Serializable
data class ReminderItem(
    val id: String,
    val title: String,
    val notes: String = "",
    val dueAt: Instant,
    val status: ReminderStatus = ReminderStatus.SCHEDULED,
    val createdAt: Instant,
    val updatedAt: Instant
)

@Serializable
data class SelectedDocument(
    val id: String,
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val extractedText: String,
    val addedAt: Instant
)

@Serializable
data class AuditEvent(
    val id: String,
    val taskId: String?,
    val eventType: String,
    val detail: String,
    val timestamp: Instant
)

@Serializable
data class SkillDefinition(
    val name: String,
    val version: Int,
    val description: String,
    val requiredPermissions: List<String>,
    val steps: List<SkillStep>,
    val requireConfirmationBeforeWrite: Boolean = true
)

@Serializable
data class SkillStep(
    val tool: String,
    val description: String = "",
    val argumentsJson: String = "{}"
)
