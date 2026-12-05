package com.aura.mobile.core.domain

import com.aura.mobile.core.domain.agent.AuditRepository
import com.aura.mobile.core.domain.agent.ConversationRepository
import com.aura.mobile.core.domain.agent.DocumentRepository
import com.aura.mobile.core.domain.agent.MemoryRepository
import com.aura.mobile.core.domain.agent.NoteRepository
import com.aura.mobile.core.domain.agent.ReminderRepository
import com.aura.mobile.core.domain.agent.TaskRepository
import com.aura.mobile.core.domain.model.AgentTask
import com.aura.mobile.core.domain.model.ApprovalDecision
import com.aura.mobile.core.domain.model.ApprovalRequest
import com.aura.mobile.core.domain.model.AuditEvent
import com.aura.mobile.core.domain.model.ChatMessage
import com.aura.mobile.core.domain.model.Conversation
import com.aura.mobile.core.domain.model.MemoryItem
import com.aura.mobile.core.domain.model.NoteItem
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.model.TaskStep
import com.aura.mobile.core.domain.model.ToolCallRecord
import com.aura.mobile.core.domain.tool.ReminderScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.util.UUID

class FakeTaskRepository : TaskRepository {
    private val tasks = MutableStateFlow<List<AgentTask>>(emptyList())
    private val steps = MutableStateFlow<List<TaskStep>>(emptyList())
    private val approvals = MutableStateFlow<List<ApprovalRequest>>(emptyList())
    val toolCalls = mutableListOf<ToolCallRecord>()

    override fun observeTasks(): Flow<List<AgentTask>> = tasks
    override fun observeSteps(taskId: String): Flow<List<TaskStep>> =
        steps.map { list -> list.filter { it.taskId == taskId } }
    override fun observePendingApprovals(): Flow<List<ApprovalRequest>> =
        approvals.map { list -> list.filter { it.decision == ApprovalDecision.PENDING } }

    override suspend fun getTask(taskId: String): AgentTask? = tasks.value.firstOrNull { it.id == taskId }
    override suspend fun getUnfinishedTasks(): List<AgentTask> = tasks.value.filter { !it.status.isTerminal() }

    override suspend fun upsertTask(task: AgentTask) {
        tasks.value = tasks.value.filterNot { it.id == task.id } + task
    }

    override suspend fun updateTaskStatus(taskId: String, status: TaskStatus, summary: String?, error: String?) {
        val existing = getTask(taskId) ?: return
        upsertTask(existing.copy(status = status, summary = summary ?: existing.summary, errorMessage = error ?: existing.errorMessage))
    }

    override suspend fun addStep(step: TaskStep) {
        steps.value = steps.value + step
    }

    override suspend fun recordToolCall(call: ToolCallRecord) {
        toolCalls.add(call)
    }

    override suspend fun createApprovalRequest(request: ApprovalRequest) {
        approvals.value = approvals.value + request
    }

    override suspend fun getApprovalRequest(approvalId: String): ApprovalRequest? =
        approvals.value.firstOrNull { it.id == approvalId }

    override suspend fun resolveApproval(approvalId: String, decision: ApprovalDecision) {
        approvals.value = approvals.value.map {
            if (it.id == approvalId) it.copy(decision = decision, decidedAt = Clock.System.now()) else it
        }
    }
}

class FakeConversationRepository : ConversationRepository {
    private val messages = mutableListOf<ChatMessage>()
    override fun observeConversations(): Flow<List<Conversation>> = MutableStateFlow(emptyList())
    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> = MutableStateFlow(messages)
    override suspend fun getOrCreateDefaultConversation(): Conversation {
        val now = Clock.System.now()
        return Conversation("default-conversation", "Test", now, now)
    }
    override suspend fun getRecentMessages(conversationId: String, limit: Int): List<ChatMessage> =
        messages.filter { it.conversationId == conversationId }.takeLast(limit)
    override suspend fun addMessage(message: ChatMessage) { messages.add(message) }
    override suspend fun updateMessageContent(messageId: String, content: String, isStreaming: Boolean) = Unit
    override suspend fun clearConversations() { messages.clear() }
    override suspend fun exportConversationsJson(): String = "[]"
}

class FakeMemoryRepository : MemoryRepository {
    private val items = mutableListOf<MemoryItem>()
    override fun observeMemories(): Flow<List<MemoryItem>> = MutableStateFlow(items)
    override suspend fun searchRelevantMemories(query: String, limit: Int): List<MemoryItem> =
        items.filter { !it.markedIncorrect }.take(limit)
    override suspend fun addMemory(item: MemoryItem) { items.add(item) }
    override suspend fun updateMemory(item: MemoryItem) {
        items.replaceAll { if (it.id == item.id) item else it }
    }
    override suspend fun deleteMemory(id: String) { items.removeAll { it.id == id } }
    override suspend fun exportMemoriesJson(): String = "[]"
    override suspend fun clearAllMemories() { items.clear() }
}

class FakeNoteRepository : NoteRepository {
    val notes = mutableListOf<NoteItem>()
    override fun observeNotes(): Flow<List<NoteItem>> = MutableStateFlow(notes)
    override suspend fun createNote(title: String, body: String, tags: List<String>): NoteItem {
        val now = Clock.System.now()
        val item = NoteItem(UUID.randomUUID().toString(), title, body, tags, now, now)
        notes.add(item)
        return item
    }
    override suspend fun searchNotes(query: String): List<NoteItem> =
        if (query.isBlank()) notes.toList()
        else notes.filter { it.title.contains(query, true) || it.body.contains(query, true) }
    override suspend fun getNoteById(id: String): NoteItem? = notes.firstOrNull { it.id == id }
    override suspend fun updateNote(id: String, title: String?, body: String?): NoteItem? {
        val idx = notes.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = notes[idx].copy(title = title ?: notes[idx].title, body = body ?: notes[idx].body)
        notes[idx] = updated
        return updated
    }
    override suspend fun deleteNoteByTitleOrId(titleOrId: String): Boolean =
        notes.removeAll { it.id == titleOrId || it.title.contains(titleOrId, true) }
}

class FakeReminderRepository : ReminderRepository {
    val reminders = mutableListOf<ReminderItem>()
    override fun observeReminders(): Flow<List<ReminderItem>> = MutableStateFlow(reminders)
    override suspend fun createReminder(title: String, dueAt: Instant, notes: String): ReminderItem {
        val now = Clock.System.now()
        val item = ReminderItem(UUID.randomUUID().toString(), title, notes, dueAt, ReminderStatus.SCHEDULED, now, now)
        reminders.add(item)
        return item
    }
    override suspend fun listReminders(includeCompleted: Boolean): List<ReminderItem> =
        reminders.filter { includeCompleted || it.status == ReminderStatus.SCHEDULED }
    override suspend fun getScheduledReminders(): List<ReminderItem> =
        reminders.filter { it.status == ReminderStatus.SCHEDULED }
    override suspend fun updateReminderStatus(idOrTitle: String, status: ReminderStatus): ReminderItem? {
        val idx = reminders.indexOfFirst { it.id == idOrTitle || it.title.contains(idOrTitle, true) }
        if (idx < 0) return null
        val updated = reminders[idx].copy(status = status)
        reminders[idx] = updated
        return updated
    }
}

class FakeReminderScheduler : ReminderScheduler {
    val scheduledIds = mutableListOf<String>()
    val cancelledIds = mutableListOf<String>()
    override fun scheduleReminder(reminder: ReminderItem) { scheduledIds.add(reminder.id) }
    override fun cancelReminder(reminderId: String) { cancelledIds.add(reminderId) }
}

class FakeDocumentRepository : DocumentRepository {
    val docs = mutableListOf<SelectedDocument>()
    override fun observeDocuments(): Flow<List<SelectedDocument>> = MutableStateFlow(docs)
    override suspend fun addDocument(doc: SelectedDocument) { docs.add(doc) }
    override suspend fun removeDocument(id: String) { docs.removeAll { it.id == id } }
    override suspend fun listDocuments(): List<SelectedDocument> = docs.toList()
    override suspend fun searchDocuments(query: String): List<SelectedDocument> =
        docs.filter { it.displayName.contains(query, true) || it.extractedText.contains(query, true) }
}

class FakeAuditRepository : AuditRepository {
    val events = mutableListOf<AuditEvent>()
    override fun observeAuditEvents(): Flow<List<AuditEvent>> = MutableStateFlow(events)
    override suspend fun log(taskId: String?, eventType: String, detail: String) {
        events.add(AuditEvent(UUID.randomUUID().toString(), taskId, eventType, detail, Clock.System.now()))
    }
}
