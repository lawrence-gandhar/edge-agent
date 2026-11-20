package com.personal.edgeagent.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every older version must survive every later upgrade unchanged, and the new tables must be usable. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        EdgeAgentDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun upgradingFromVersion1KeepsLogRowsAndAddsTheSecurityTables() {
        helper.createDatabase(DB_NAME, 1).apply {
            execSQL(
                "INSERT INTO log_entries (timestampMillis, status, message) VALUES (42, 'INFO', 'kept across upgrade')",
            )
            close()
        }

        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 2, true)

        upgraded.query("SELECT message FROM log_entries").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("kept across upgrade", it.getString(0))
        }
        listOf("approvals", "audit_log", "tool_journal").forEach { table ->
            upgraded.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                assertEquals("$table starts empty", 0, it.getInt(0))
            }
        }
    }

    @Test
    fun upgradingStraightFromVersion1ToTheCurrentVersionKeepsLogsAndAddsAllTables() {
        helper.createDatabase(DB_NAME, 1).apply {
            execSQL("INSERT INTO log_entries (timestampMillis, status, message) VALUES (7, 'INFO', 'v1 row')")
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, EdgeAgentDatabase.VERSION, true)
        upgraded.query("SELECT message FROM log_entries").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("v1 row", it.getString(0))
        }
        STATE_TABLES.forEach { assertEmptyTable(upgraded, it) }
    }

    @Test
    fun upgradingFromVersion2KeepsApprovalsAuditAndJournalRows() {
        helper.createDatabase(DB_NAME, 2).apply {
            execSQL(
                "INSERT INTO approvals (id, taskId, agentId, toolName, argsDigest, encryptedSummary, encryptedArgs, " +
                    "risk, createdAtMillis, expiresAtMillis, status, nonce) " +
                    "VALUES ('a1','t','g','ui.click','d','s','a','HIGH',1,2,'PENDING','n')",
            )
            execSQL(
                "INSERT INTO audit_log (timestampMillis, taskId, agentId, toolName, argsDigest, outcome, detail) " +
                    "VALUES (5,'t','g','ui.click','d','EXECUTED','ok')",
            )
            execSQL(
                "INSERT INTO tool_journal (idempotencyKey, toolName, argsDigest, status, startedAtMillis) " +
                    "VALUES ('k','ui.click','d','COMPLETED',9)",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 3, true)
        listOf("approvals", "audit_log", "tool_journal").forEach { table ->
            upgraded.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                assertEquals("$table kept its row", 1, it.getInt(0))
            }
        }
        V3_TABLES.forEach { assertEmptyTable(upgraded, it) }
    }

    @Test
    fun upgradingFromVersion3KeepsSharedStateAndAddsAnEmptyModelsTable() {
        helper.createDatabase(DB_NAME, 3).apply {
            execSQL(
                "INSERT INTO shared_state (scope, `key`, encryptedValue, version, updatedBy, updatedAtMillis) " +
                    "VALUES ('s','k','v',1,'a',1)",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 4, true)
        upgraded.query("SELECT COUNT(*) FROM shared_state").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        assertEmptyTable(upgraded, "models")
    }

    @Test
    fun upgradingFromVersion4KeepsModelsAndAddsAnEmptyAgentSettingsTable() {
        helper.createDatabase(DB_NAME, 4).apply {
            execSQL(
                "INSERT INTO models (id, displayName, path, sizeBytes, sha256, providerId) " +
                    "VALUES ('m','Gemma','/p',1,'h','litert-lm')",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 5, true)
        upgraded.query("SELECT COUNT(*) FROM models").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        assertEmptyTable(upgraded, "agent_configs")
    }

    @Test
    fun upgradingFromVersion5KeepsTasksAndAddsTheWorkflowAndMemoryTables() {
        helper.createDatabase(DB_NAME, 5).apply {
            execSQL(
                "INSERT INTO tasks (id, planId, parentId, agentId, encryptedGoal, status, createdAtMillis, " +
                    "updatedAtMillis) VALUES ('t','p',NULL,'device','g','SUCCEEDED',1,1)",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 6, true)
        upgraded.query("SELECT status, ownerProcess FROM tasks").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("SUCCEEDED", it.getString(0))
            assertEquals("a task from before Phase 8 has no owner", true, it.isNull(1))
        }
        V6_TABLES.forEach { assertEmptyTable(upgraded, it) }
    }

    @Test
    fun upgradingFromVersion6KeepsModelsAndAddsAnEmptyVoiceAssetsTable() {
        helper.createDatabase(DB_NAME, 6).apply {
            execSQL(
                "INSERT INTO models (id, displayName, path, sizeBytes, sha256, providerId) " +
                    "VALUES ('m','Gemma','/p',1,'h','litert-lm')",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 7, true)
        upgraded.query("SELECT COUNT(*) FROM models").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        assertEmptyTable(upgraded, "voice_assets")
    }

    @Test
    fun upgradingFromVersion7KeepsVoiceAssetsAndAddsEmptyCallTables() {
        helper.createDatabase(DB_NAME, 7).apply {
            execSQL(
                "INSERT INTO voice_assets (id, displayName, kind, language, version, licence, path, sizeBytes, sha256) " +
                    "VALUES ('v','Voice','TTS','en','1','x','/p',1,'h')",
            )
            close()
        }
        val upgraded = helper.runMigrationsAndValidate(DB_NAME, 8, true)
        upgraded.query("SELECT COUNT(*) FROM voice_assets").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        CALL_TABLES.forEach { assertEmptyTable(upgraded, it) }
    }

    private fun assertEmptyTable(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String) {
        db.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            assertEquals("$table starts empty", 0, it.getInt(0))
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        val V3_TABLES = listOf("shared_state", "tasks", "artifacts", "event_log")
        val V6_TABLES = listOf("workflows", "workflow_runs", "memory_items", "conversation_turns")
        val CALL_TABLES = listOf("call_scripts", "call_transcripts")
        val STATE_TABLES = V3_TABLES + "models" + "agent_configs" + V6_TABLES + "voice_assets" + CALL_TABLES
    }
}
