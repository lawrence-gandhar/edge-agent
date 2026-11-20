package com.personal.edgeagent.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The single local database. Schemas are exported to core/database/schemas for migration tests.
 * Version 2 (Phase 3) added approvals, audit and the tool journal; version 3 (Phase 4) adds shared state, tasks,
 * artifacts and the event log; version 4 (Phase 6) adds the imported-models table; version 5 (Phase 7) adds
 * agent settings; version 6 (Phase 8) adds workflows, workflow runs, memory items, conversation turns and the
 * owning process of a task; version 7 (Phase 12) adds the imported voice-model bundles; version 8 (Phase 21) adds
 * call scripts and call transcripts.
 * Earlier data is kept as is.
 */
@Database(
    entities = [
        LogEntryEntity::class,
        ApprovalEntity::class,
        AuditEntity::class,
        ToolJournalEntity::class,
        SharedStateEntity::class,
        TaskEntity::class,
        ArtifactEntity::class,
        EventEntity::class,
        ModelEntity::class,
        AgentConfigEntity::class,
        WorkflowEntity::class,
        WorkflowRunEntity::class,
        MemoryItemEntity::class,
        ConversationTurnEntity::class,
        VoiceAssetEntity::class,
        CallScriptEntity::class,
        CallTranscriptEntity::class,
    ],
    version = EdgeAgentDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
    ],
)
// One abstract accessor per DAO is how Room exposes them, so the count grows with the tables.
@Suppress("TooManyFunctions")
abstract class EdgeAgentDatabase : RoomDatabase() {
    abstract fun logDao(): LogDao
    abstract fun approvalDao(): ApprovalDao
    abstract fun auditDao(): AuditDao
    abstract fun toolJournalDao(): ToolJournalDao
    abstract fun sharedStateDao(): SharedStateDao
    abstract fun taskDao(): TaskDao
    abstract fun artifactDao(): ArtifactDao
    abstract fun eventDao(): EventDao
    abstract fun modelDao(): ModelDao
    abstract fun agentConfigDao(): AgentConfigDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun workflowRunDao(): WorkflowRunDao
    abstract fun memoryItemDao(): MemoryItemDao
    abstract fun conversationDao(): ConversationDao
    abstract fun voiceAssetDao(): VoiceAssetDao
    abstract fun callScriptDao(): CallScriptDao
    abstract fun callTranscriptDao(): CallTranscriptDao

    companion object {
        const val VERSION = 8
        const val NAME = "edge_agent.db"
    }
}
