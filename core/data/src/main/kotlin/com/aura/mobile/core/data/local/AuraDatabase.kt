package com.aura.mobile.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MemoryEntity::class,
        MemoryFtsEntity::class,
        NoteEntity::class,
        ReminderEntity::class,
        SelectedDocumentEntity::class,
        AgentTaskEntity::class,
        TaskStepEntity::class,
        ToolCallEntity::class,
        ApprovalRequestEntity::class,
        AuditEventEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AuraDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun noteDao(): NoteDao
    abstract fun reminderDao(): ReminderDao
    abstract fun documentDao(): DocumentDao
    abstract fun taskDao(): TaskDao
    abstract fun auditDao(): AuditDao

    companion object {
        fun create(context: Context): AuraDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AuraDatabase::class.java,
                "aura_local.db"
            )
                .fallbackToDestructiveMigration()
                .build()
    }
}
