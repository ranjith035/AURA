package com.aura.mobile.core.domain.agent

import com.aura.mobile.core.domain.model.AgentTask
import com.aura.mobile.core.domain.model.ApprovalDecision
import com.aura.mobile.core.domain.model.ApprovalRequest
import com.aura.mobile.core.domain.model.AuditEvent
import com.aura.mobile.core.domain.model.ChatMessage
import com.aura.mobile.core.domain.model.Conversation
import com.aura.mobile.core.domain.model.MemoryCategory
import com.aura.mobile.core.domain.model.MemoryItem
import com.aura.mobile.core.domain.model.NoteItem
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.model.TaskStep
import com.aura.mobile.core.domain.model.ToolCallRecord
import kotlinx.coroutines.flow.Flow

interface TaskRepository {
    fun observeTasks(): Flow<List<AgentTask>>
    fun observeSteps(taskId: String): Flow<List<TaskStep>>
    fun observePendingApprovals(): Flow<List<ApprovalRequest>>
    suspend fun getTask(taskId: String): AgentTask?
    suspend fun getUnfinishedTasks(): List<AgentTask>
    suspend fun upsertTask(task: AgentTask)
    suspend fun updateTaskStatus(taskId: String, status: TaskStatus, summary: String? = null, error: String? = null)
    suspend fun addStep(step: TaskStep)
    suspend fun recordToolCall(call: ToolCallRecord)
    suspend fun createApprovalRequest(request: ApprovalRequest)
    suspend fun getApprovalRequest(approvalId: String): ApprovalRequest?
    suspend fun resolveApproval(approvalId: String, decision: ApprovalDecision)
}

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun getOrCreateDefaultConversation(): Conversation
    suspend fun getRecentMessages(conversationId: String, limit: Int = 12): List<ChatMessage>
    suspend fun addMessage(message: ChatMessage)
    suspend fun updateMessageContent(messageId: String, content: String, isStreaming: Boolean)
    suspend fun clearConversations()
    suspend fun exportConversationsJson(): String
}

interface MemoryRepository {
    fun observeMemories(): Flow<List<MemoryItem>>
    suspend fun searchRelevantMemories(query: String, limit: Int = 5): List<MemoryItem>
    suspend fun addMemory(item: MemoryItem)
    suspend fun updateMemory(item: MemoryItem)
    suspend fun deleteMemory(id: String)
    suspend fun exportMemoriesJson(): String
    suspend fun clearAllMemories()
}

interface NoteRepository {
    fun observeNotes(): Flow<List<NoteItem>>
    suspend fun createNote(title: String, body: String, tags: List<String> = emptyList()): NoteItem
    suspend fun searchNotes(query: String): List<NoteItem>
    suspend fun getNoteById(id: String): NoteItem?
    suspend fun updateNote(id: String, title: String?, body: String?): NoteItem?
    suspend fun deleteNoteByTitleOrId(titleOrId: String): Boolean
}

interface ReminderRepository {
    fun observeReminders(): Flow<List<ReminderItem>>
    suspend fun createReminder(title: String, dueAt: kotlinx.datetime.Instant, notes: String = ""): ReminderItem
    suspend fun listReminders(includeCompleted: Boolean = false): List<ReminderItem>
    suspend fun getScheduledReminders(): List<ReminderItem>
    suspend fun updateReminderStatus(idOrTitle: String, status: ReminderStatus): ReminderItem?
}

interface DocumentRepository {
    fun observeDocuments(): Flow<List<SelectedDocument>>
    suspend fun addDocument(doc: SelectedDocument)
    suspend fun removeDocument(id: String)
    suspend fun listDocuments(): List<SelectedDocument>
    suspend fun searchDocuments(query: String): List<SelectedDocument>
}

interface AuditRepository {
    fun observeAuditEvents(): Flow<List<AuditEvent>>
    suspend fun log(taskId: String?, eventType: String, detail: String)
}
