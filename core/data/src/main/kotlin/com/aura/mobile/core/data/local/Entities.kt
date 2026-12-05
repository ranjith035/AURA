package com.aura.mobile.core.data.local

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "messages",
    indices = [Index("conversationId"), Index("timestampEpochMs")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val timestampEpochMs: Long,
    val taskId: String?,
    val isStreaming: Boolean,
    val imagePath: String? = null
)

@Entity(tableName = "memory_items")
data class MemoryEntity(
    @PrimaryKey val id: String,
    val content: String,
    val category: String,
    val sourceType: String,
    val sourceId: String,
    val createdAtEpochMs: Long,
    val lastConfirmedAtEpochMs: Long,
    val confidence: Float,
    val userApproved: Boolean,
    val pinned: Boolean,
    val markedIncorrect: Boolean
)

@Fts4(contentEntity = MemoryEntity::class)
@Entity(tableName = "memory_fts")
data class MemoryFtsEntity(
    val content: String,
    val category: String
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val tagsJson: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String,
    val dueAtEpochMs: Long,
    val status: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "selected_documents")
data class SelectedDocumentEntity(
    @PrimaryKey val id: String,
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val extractedText: String,
    val addedAtEpochMs: Long
)

@Entity(tableName = "tasks")
data class AgentTaskEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val userRequest: String,
    val status: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val currentStep: Int,
    val toolCallCount: Int,
    val checkpointJson: String?,
    val summary: String?,
    val errorMessage: String?
)

@Entity(
    tableName = "task_steps",
    indices = [Index("taskId")]
)
data class TaskStepEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val stepIndex: Int,
    val type: String,
    val title: String,
    val detail: String,
    val timestampEpochMs: Long
)

@Entity(
    tableName = "tool_calls",
    indices = [Index("taskId"), Index("idempotencyKey")]
)
data class ToolCallEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val toolName: String,
    val argumentsJson: String,
    val idempotencyKey: String,
    val status: String,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "approvals",
    indices = [Index("taskId")]
)
data class ApprovalRequestEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val toolCallId: String,
    val toolName: String,
    val argumentsJson: String,
    val reason: String,
    val riskTier: String,
    val decision: String,
    val createdAtEpochMs: Long,
    val decidedAtEpochMs: Long?
)

@Entity(
    tableName = "audit_events",
    indices = [Index("timestampEpochMs")]
)
data class AuditEventEntity(
    @PrimaryKey val id: String,
    val taskId: String?,
    val eventType: String,
    val detail: String,
    val timestampEpochMs: Long
)
