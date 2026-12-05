package com.aura.mobile.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getLatest(): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversationEntity)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestampEpochMs ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestampEpochMs DESC LIMIT :limit")
    suspend fun getRecentMessages(conversationId: String, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestampEpochMs ASC")
    suspend fun getAllMessages(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: MessageEntity)

    @Query("UPDATE messages SET content = :content, isStreaming = :isStreaming WHERE id = :messageId")
    suspend fun updateMessage(messageId: String, content: String, isStreaming: Boolean)

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    @Query("DELETE FROM conversations")
    suspend fun clearConversations()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_items ORDER BY pinned DESC, lastConfirmedAtEpochMs DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memory_items WHERE markedIncorrect = 0 ORDER BY pinned DESC, lastConfirmedAtEpochMs DESC")
    suspend fun getAllValid(): List<MemoryEntity>

    @Query(
        """
        SELECT memory_items.* FROM memory_items
        JOIN memory_fts ON memory_items.rowid = memory_fts.rowid
        WHERE memory_fts MATCH :ftsQuery AND memory_items.markedIncorrect = 0
        """
    )
    suspend fun searchFts(ftsQuery: String): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MemoryEntity)

    @Update
    suspend fun update(entity: MemoryEntity)

    @Query("DELETE FROM memory_items WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM memory_items")
    suspend fun clearAll()
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE title LIKE '%' || :query || '%' OR body LIKE '%' || :query || '%' ORDER BY updatedAtEpochMs DESC")
    suspend fun search(query: String): List<NoteEntity>

    @Query("SELECT * FROM notes ORDER BY updatedAtEpochMs DESC")
    suspend fun getAll(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY dueAtEpochMs ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE status = 'SCHEDULED' ORDER BY dueAtEpochMs ASC")
    suspend fun getScheduled(): List<ReminderEntity>

    @Query("SELECT * FROM reminders ORDER BY dueAtEpochMs ASC")
    suspend fun getAll(): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReminderEntity)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM selected_documents ORDER BY addedAtEpochMs DESC")
    fun observeAll(): Flow<List<SelectedDocumentEntity>>

    @Query("SELECT * FROM selected_documents ORDER BY addedAtEpochMs DESC")
    suspend fun getAll(): List<SelectedDocumentEntity>

    @Query("SELECT * FROM selected_documents WHERE displayName LIKE '%' || :query || '%' OR extractedText LIKE '%' || :query || '%' ORDER BY addedAtEpochMs DESC")
    suspend fun search(query: String): List<SelectedDocumentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SelectedDocumentEntity)

    @Query("DELETE FROM selected_documents WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY createdAtEpochMs DESC")
    fun observeTasks(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM task_steps WHERE taskId = :taskId ORDER BY stepIndex ASC")
    fun observeSteps(taskId: String): Flow<List<TaskStepEntity>>

    @Query("SELECT * FROM approvals WHERE decision = 'PENDING' ORDER BY createdAtEpochMs DESC")
    fun observePendingApprovals(): Flow<List<ApprovalRequestEntity>>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTask(taskId: String): AgentTaskEntity?

    @Query("SELECT * FROM tasks WHERE status IN ('QUEUED', 'RUNNING', 'PAUSED', 'AWAITING_APPROVAL')")
    suspend fun getUnfinishedTasks(): List<AgentTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(entity: AgentTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(entity: TaskStepEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertToolCall(entity: ToolCallEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertApproval(entity: ApprovalRequestEntity)

    @Query("SELECT * FROM approvals WHERE id = :approvalId LIMIT 1")
    suspend fun getApproval(approvalId: String): ApprovalRequestEntity?

    @Query("UPDATE approvals SET decision = :decision, decidedAtEpochMs = :decidedAtEpochMs WHERE id = :approvalId")
    suspend fun resolveApproval(approvalId: String, decision: String, decidedAtEpochMs: Long)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_events ORDER BY timestampEpochMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<AuditEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AuditEventEntity)
}
