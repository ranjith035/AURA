package com.aura.mobile.core.data.repository

import com.aura.mobile.core.data.local.AgentTaskEntity
import com.aura.mobile.core.data.local.ApprovalRequestEntity
import com.aura.mobile.core.data.local.AuditDao
import com.aura.mobile.core.data.local.AuditEventEntity
import com.aura.mobile.core.data.local.ConversationDao
import com.aura.mobile.core.data.local.ConversationEntity
import com.aura.mobile.core.data.local.DocumentDao
import com.aura.mobile.core.data.local.MemoryDao
import com.aura.mobile.core.data.local.MemoryEntity
import com.aura.mobile.core.data.local.MessageEntity
import com.aura.mobile.core.data.local.NoteDao
import com.aura.mobile.core.data.local.NoteEntity
import com.aura.mobile.core.data.local.ReminderDao
import com.aura.mobile.core.data.local.ReminderEntity
import com.aura.mobile.core.data.local.SelectedDocumentEntity
import com.aura.mobile.core.data.local.TaskDao
import com.aura.mobile.core.data.local.TaskStepEntity
import com.aura.mobile.core.data.local.ToolCallEntity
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
import com.aura.mobile.core.domain.model.MemoryCategory
import com.aura.mobile.core.domain.model.MemoryItem
import com.aura.mobile.core.domain.model.MessageRole
import com.aura.mobile.core.domain.model.NoteItem
import com.aura.mobile.core.domain.model.ReminderItem
import com.aura.mobile.core.domain.model.ReminderStatus
import com.aura.mobile.core.domain.model.SelectedDocument
import com.aura.mobile.core.domain.model.StepType
import com.aura.mobile.core.domain.model.TaskStatus
import com.aura.mobile.core.domain.model.TaskStep
import com.aura.mobile.core.domain.model.ToolCallRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class RoomTaskRepository(
    private val taskDao: TaskDao
) : TaskRepository {

    override fun observeTasks(): Flow<List<AgentTask>> =
        taskDao.observeTasks().map { list -> list.map { it.toDomain() } }

    override fun observeSteps(taskId: String): Flow<List<TaskStep>> =
        taskDao.observeSteps(taskId).map { list -> list.map { it.toDomain() } }

    override fun observePendingApprovals(): Flow<List<ApprovalRequest>> =
        taskDao.observePendingApprovals().map { list -> list.map { it.toDomain() } }

    override suspend fun getTask(taskId: String): AgentTask? =
        taskDao.getTask(taskId)?.toDomain()

    override suspend fun getUnfinishedTasks(): List<AgentTask> =
        taskDao.getUnfinishedTasks().map { it.toDomain() }

    override suspend fun upsertTask(task: AgentTask) {
        taskDao.upsertTask(task.toEntity())
    }

    override suspend fun updateTaskStatus(
        taskId: String,
        status: TaskStatus,
        summary: String?,
        error: String?
    ) {
        val existing = taskDao.getTask(taskId) ?: return
        taskDao.upsertTask(
            existing.copy(
                status = status.name,
                updatedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
                summary = summary ?: existing.summary,
                errorMessage = error ?: existing.errorMessage
            )
        )
    }

    override suspend fun addStep(step: TaskStep) {
        taskDao.insertStep(step.toEntity())
    }

    override suspend fun recordToolCall(call: ToolCallRecord) {
        taskDao.insertToolCall(call.toEntity())
    }

    override suspend fun createApprovalRequest(request: ApprovalRequest) {
        taskDao.insertApproval(request.toEntity())
    }

    override suspend fun getApprovalRequest(approvalId: String): ApprovalRequest? =
        taskDao.getApproval(approvalId)?.toDomain()

    override suspend fun resolveApproval(approvalId: String, decision: ApprovalDecision) {
        taskDao.resolveApproval(
            approvalId = approvalId,
            decision = decision.name,
            decidedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        )
    }
}

class RoomConversationRepository(
    private val conversationDao: ConversationDao,
    private val json: Json = Json { prettyPrint = true }
) : ConversationRepository {

    override fun observeConversations(): Flow<List<Conversation>> =
        conversationDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        conversationDao.observeMessages(conversationId).map { list -> list.map { it.toDomain() } }

    override suspend fun getOrCreateDefaultConversation(): Conversation {
        val latest = conversationDao.getLatest()
        if (latest != null) return latest.toDomain()
        val now = Clock.System.now()
        val created = Conversation(
            id = "default-conversation",
            title = "AURA Assistant",
            createdAt = now,
            updatedAt = now
        )
        conversationDao.upsert(created.toEntity())
        return created
    }

    override suspend fun getRecentMessages(conversationId: String, limit: Int): List<ChatMessage> =
        conversationDao.getRecentMessages(conversationId, limit).reversed().map { it.toDomain() }

    override suspend fun addMessage(message: ChatMessage) {
        conversationDao.insertMessage(message.toEntity())
    }

    override suspend fun updateMessageContent(messageId: String, content: String, isStreaming: Boolean) {
        conversationDao.updateMessage(messageId, content, isStreaming)
    }

    override suspend fun clearConversations() {
        conversationDao.clearMessages()
        conversationDao.clearConversations()
    }

    override suspend fun exportConversationsJson(): String {
        val messages = conversationDao.getAllMessages().map { it.toDomain() }
        return json.encodeToString(messages)
    }
}

class RoomMemoryRepository(
    private val memoryDao: MemoryDao,
    private val json: Json = Json { prettyPrint = true }
) : MemoryRepository {

    override fun observeMemories(): Flow<List<MemoryItem>> =
        memoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun searchRelevantMemories(query: String, limit: Int): List<MemoryItem> {
        val tokens = query.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }
            .distinct()

        val ftsMatches = if (tokens.isNotEmpty()) {
            val ftsQuery = tokens.joinToString(" OR ") { "$it*" }
            runCatching { memoryDao.searchFts(ftsQuery) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val allValid = memoryDao.getAllValid()
        val ftsIds = ftsMatches.map { it.id }.toSet()
        val nowMs = Clock.System.now().toEpochMilliseconds()

        return allValid
            .map { entity ->
                val item = entity.toDomain()
                var score = 0.0
                if (item.id in ftsIds) score += 4.0
                if (item.pinned) score += 3.0
                val lowerContent = item.content.lowercase()
                score += tokens.count { it in lowerContent } * 1.5
                val ageDays = ((nowMs - item.lastConfirmedAt.toEpochMilliseconds()).coerceAtLeast(0L)) / 86_400_000.0
                score += 1.0 / (1.0 + ageDays * 0.1)
                item to score
            }
            .filter { (item, score) -> item.pinned || score > 1.2 || tokens.isEmpty() }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    override suspend fun addMemory(item: MemoryItem) {
        memoryDao.upsert(item.toEntity())
    }

    override suspend fun updateMemory(item: MemoryItem) {
        memoryDao.update(item.toEntity())
    }

    override suspend fun deleteMemory(id: String) {
        memoryDao.deleteById(id)
    }

    override suspend fun exportMemoriesJson(): String {
        val items = memoryDao.getAllValid().map { it.toDomain() }
        return json.encodeToString(items)
    }

    override suspend fun clearAllMemories() {
        memoryDao.clearAll()
    }
}

class RoomNoteRepository(
    private val noteDao: NoteDao,
    private val json: Json = Json
) : NoteRepository {

    override fun observeNotes(): Flow<List<NoteItem>> =
        noteDao.observeAll().map { list -> list.map { it.toDomain(json) } }

    override suspend fun createNote(title: String, body: String, tags: List<String>): NoteItem {
        val now = Clock.System.now()
        val item = NoteItem(
            id = UUID.randomUUID().toString(),
            title = title,
            body = body,
            tags = tags,
            createdAt = now,
            updatedAt = now
        )
        noteDao.upsert(item.toEntity(json))
        return item
    }

    override suspend fun searchNotes(query: String): List<NoteItem> {
        val rows = if (query.isBlank()) noteDao.getAll() else noteDao.search(query)
        return rows.map { it.toDomain(json) }
    }

    override suspend fun getNoteById(id: String): NoteItem? =
        noteDao.getById(id)?.toDomain(json)

    override suspend fun updateNote(id: String, title: String?, body: String?): NoteItem? {
        val existing = noteDao.getById(id)?.toDomain(json) ?: return null
        val updated = existing.copy(
            title = title ?: existing.title,
            body = body ?: existing.body,
            updatedAt = Clock.System.now()
        )
        noteDao.upsert(updated.toEntity(json))
        return updated
    }

    override suspend fun deleteNoteByTitleOrId(titleOrId: String): Boolean {
        val all = noteDao.getAll()
        val target = all.firstOrNull {
            it.id == titleOrId || it.title.equals(titleOrId, ignoreCase = true)
        } ?: all.firstOrNull {
            it.title.contains(titleOrId, ignoreCase = true)
        } ?: return false
        noteDao.deleteById(target.id)
        return true
    }
}

class RoomReminderRepository(
    private val reminderDao: ReminderDao
) : ReminderRepository {

    override fun observeReminders(): Flow<List<ReminderItem>> =
        reminderDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun createReminder(title: String, dueAt: Instant, notes: String): ReminderItem {
        val now = Clock.System.now()
        val item = ReminderItem(
            id = UUID.randomUUID().toString(),
            title = title,
            notes = notes,
            dueAt = dueAt,
            status = ReminderStatus.SCHEDULED,
            createdAt = now,
            updatedAt = now
        )
        reminderDao.upsert(item.toEntity())
        return item
    }

    override suspend fun listReminders(includeCompleted: Boolean): List<ReminderItem> =
        reminderDao.getAll()
            .map { it.toDomain() }
            .filter { includeCompleted || it.status == ReminderStatus.SCHEDULED }

    override suspend fun getScheduledReminders(): List<ReminderItem> =
        reminderDao.getScheduled().map { it.toDomain() }

    override suspend fun updateReminderStatus(idOrTitle: String, status: ReminderStatus): ReminderItem? {
        val all = reminderDao.getAll()
        val target = all.firstOrNull {
            it.id == idOrTitle || it.title.equals(idOrTitle, ignoreCase = true)
        } ?: all.firstOrNull {
            it.title.contains(idOrTitle, ignoreCase = true)
        } ?: return null

        val updated = target.copy(
            status = status.name,
            updatedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        )
        reminderDao.upsert(updated)
        return updated.toDomain()
    }
}

class RoomDocumentRepository(
    private val documentDao: DocumentDao
) : DocumentRepository {

    override fun observeDocuments(): Flow<List<SelectedDocument>> =
        documentDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun addDocument(doc: SelectedDocument) {
        documentDao.upsert(doc.toEntity())
    }

    override suspend fun removeDocument(id: String) {
        documentDao.deleteById(id)
    }

    override suspend fun listDocuments(): List<SelectedDocument> =
        documentDao.getAll().map { it.toDomain() }

    override suspend fun searchDocuments(query: String): List<SelectedDocument> {
        val rows = if (query.isBlank()) documentDao.getAll() else documentDao.search(query)
        return rows.map { it.toDomain() }
    }
}

class RoomAuditRepository(
    private val auditDao: AuditDao
) : AuditRepository {

    override fun observeAuditEvents(): Flow<List<AuditEvent>> =
        auditDao.observeRecent().map { list -> list.map { it.toDomain() } }

    override suspend fun log(taskId: String?, eventType: String, detail: String) {
        auditDao.insert(
            AuditEventEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                eventType = eventType,
                detail = detail,
                timestampEpochMs = Clock.System.now().toEpochMilliseconds()
            )
        )
    }
}

// --- Entity <-> Domain Mappers ---

private fun ConversationEntity.toDomain() = Conversation(
    id = id,
    title = title,
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    updatedAt = Instant.fromEpochMilliseconds(updatedAtEpochMs)
)

private fun Conversation.toEntity() = ConversationEntity(
    id = id,
    title = title,
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    updatedAtEpochMs = updatedAt.toEpochMilliseconds()
)

private fun MessageEntity.toDomain() = ChatMessage(
    id = id,
    conversationId = conversationId,
    role = MessageRole.valueOf(role),
    content = content,
    timestamp = Instant.fromEpochMilliseconds(timestampEpochMs),
    taskId = taskId,
    isStreaming = isStreaming,
    imagePath = imagePath
)

private fun ChatMessage.toEntity() = MessageEntity(
    id = id,
    conversationId = conversationId,
    role = role.name,
    content = content,
    timestampEpochMs = timestamp.toEpochMilliseconds(),
    taskId = taskId,
    isStreaming = isStreaming,
    imagePath = imagePath
)

private fun MemoryEntity.toDomain() = MemoryItem(
    id = id,
    content = content,
    category = MemoryCategory.valueOf(category),
    sourceType = sourceType,
    sourceId = sourceId,
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    lastConfirmedAt = Instant.fromEpochMilliseconds(lastConfirmedAtEpochMs),
    confidence = confidence,
    userApproved = userApproved,
    pinned = pinned,
    markedIncorrect = markedIncorrect
)

private fun MemoryItem.toEntity() = MemoryEntity(
    id = id,
    content = content,
    category = category.name,
    sourceType = sourceType,
    sourceId = sourceId,
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    lastConfirmedAtEpochMs = lastConfirmedAt.toEpochMilliseconds(),
    confidence = confidence,
    userApproved = userApproved,
    pinned = pinned,
    markedIncorrect = markedIncorrect
)

private fun NoteEntity.toDomain(json: Json) = NoteItem(
    id = id,
    title = title,
    body = body,
    tags = runCatching { json.decodeFromString<List<String>>(tagsJson) }.getOrDefault(emptyList()),
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    updatedAt = Instant.fromEpochMilliseconds(updatedAtEpochMs)
)

private fun NoteItem.toEntity(json: Json) = NoteEntity(
    id = id,
    title = title,
    body = body,
    tagsJson = json.encodeToString(tags),
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    updatedAtEpochMs = updatedAt.toEpochMilliseconds()
)

private fun ReminderEntity.toDomain() = ReminderItem(
    id = id,
    title = title,
    notes = notes,
    dueAt = Instant.fromEpochMilliseconds(dueAtEpochMs),
    status = ReminderStatus.valueOf(status),
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    updatedAt = Instant.fromEpochMilliseconds(updatedAtEpochMs)
)

private fun ReminderItem.toEntity() = ReminderEntity(
    id = id,
    title = title,
    notes = notes,
    dueAtEpochMs = dueAt.toEpochMilliseconds(),
    status = status.name,
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    updatedAtEpochMs = updatedAt.toEpochMilliseconds()
)

private fun SelectedDocumentEntity.toDomain() = SelectedDocument(
    id = id,
    uri = uri,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    extractedText = extractedText,
    addedAt = Instant.fromEpochMilliseconds(addedAtEpochMs)
)

private fun SelectedDocument.toEntity() = SelectedDocumentEntity(
    id = id,
    uri = uri,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    extractedText = extractedText,
    addedAtEpochMs = addedAt.toEpochMilliseconds()
)

private fun AgentTaskEntity.toDomain() = AgentTask(
    id = id,
    conversationId = conversationId,
    userRequest = userRequest,
    status = TaskStatus.valueOf(status),
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    updatedAt = Instant.fromEpochMilliseconds(updatedAtEpochMs),
    currentStep = currentStep,
    toolCallCount = toolCallCount,
    checkpointJson = checkpointJson,
    summary = summary,
    errorMessage = errorMessage
)

private fun AgentTask.toEntity() = AgentTaskEntity(
    id = id,
    conversationId = conversationId,
    userRequest = userRequest,
    status = status.name,
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    updatedAtEpochMs = updatedAt.toEpochMilliseconds(),
    currentStep = currentStep,
    toolCallCount = toolCallCount,
    checkpointJson = checkpointJson,
    summary = summary,
    errorMessage = errorMessage
)

private fun TaskStepEntity.toDomain() = TaskStep(
    id = id,
    taskId = taskId,
    stepIndex = stepIndex,
    type = StepType.valueOf(type),
    title = title,
    detail = detail,
    timestamp = Instant.fromEpochMilliseconds(timestampEpochMs)
)

private fun TaskStep.toEntity() = TaskStepEntity(
    id = id,
    taskId = taskId,
    stepIndex = stepIndex,
    type = type.name,
    title = title,
    detail = detail,
    timestampEpochMs = timestamp.toEpochMilliseconds()
)

private fun ToolCallRecord.toEntity() = ToolCallEntity(
    id = id,
    taskId = taskId,
    toolName = toolName,
    argumentsJson = argumentsJson,
    idempotencyKey = idempotencyKey,
    status = status.name,
    createdAtEpochMs = createdAt.toEpochMilliseconds()
)

private fun ApprovalRequestEntity.toDomain() = ApprovalRequest(
    id = id,
    taskId = taskId,
    toolCallId = toolCallId,
    toolName = toolName,
    argumentsJson = argumentsJson,
    reason = reason,
    riskTier = riskTier,
    decision = ApprovalDecision.valueOf(decision),
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
    decidedAt = decidedAtEpochMs?.let { Instant.fromEpochMilliseconds(it) }
)

private fun ApprovalRequest.toEntity() = ApprovalRequestEntity(
    id = id,
    taskId = taskId,
    toolCallId = toolCallId,
    toolName = toolName,
    argumentsJson = argumentsJson,
    reason = reason,
    riskTier = riskTier,
    decision = decision.name,
    createdAtEpochMs = createdAt.toEpochMilliseconds(),
    decidedAtEpochMs = decidedAt?.toEpochMilliseconds()
)

private fun AuditEventEntity.toDomain() = AuditEvent(
    id = id,
    taskId = taskId,
    eventType = eventType,
    detail = detail,
    timestamp = Instant.fromEpochMilliseconds(timestampEpochMs)
)
