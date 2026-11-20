package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.domain.telecom.ScriptStore
import com.personal.edgeagent.domain.telecom.TranscriptJson
import com.personal.edgeagent.domain.telecom.TranscriptStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** A saved call script. The name stays plain (scripts are found by name); the words are ciphertext. */
@Entity(tableName = "call_scripts", indices = [Index(value = ["name"], unique = true)])
data class CallScriptEntity(
    @PrimaryKey val id: String,
    val name: String,
    val encryptedText: String,
    val useModel: Boolean,
    val encryptedPrompt: String,
)

/** One call's words, text only. [encryptedBody] is the sealed [TranscriptJson]; the time stays plain for ordering. */
@Entity(tableName = "call_transcripts", indices = [Index("startedAtMillis")])
data class CallTranscriptEntity(
    @PrimaryKey val id: String,
    val startedAtMillis: Long,
    val encryptedBody: String,
)

@Dao
interface CallScriptDao {
    @Query("SELECT * FROM call_scripts ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<CallScriptEntity>>

    @Query("SELECT * FROM call_scripts WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): CallScriptEntity?

    @Query("SELECT COUNT(*) FROM call_scripts")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(entity: CallScriptEntity)

    @Query("DELETE FROM call_scripts WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface CallTranscriptDao {
    @Query("SELECT * FROM call_transcripts ORDER BY startedAtMillis DESC")
    fun observeAll(): Flow<List<CallTranscriptEntity>>

    @Upsert
    suspend fun upsert(entity: CallTranscriptEntity)

    @Query("DELETE FROM call_transcripts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM call_transcripts")
    suspend fun deleteAll()
}

private val DEFAULT_SCRIPTS = listOf(
    "Busy" to "Hello, this is an assistant answering for the owner of this phone. They are busy right now. " +
        "Please call back later or send a message. Thank you.",
    "Call you later" to "Hello, this is an assistant answering for the owner of this phone. " +
        "They will call you back later. Thank you.",
)

private fun scriptId(name: String) = "script-" + name.lowercase().replace(' ', '-')

class RoomScriptStore(private val dao: CallScriptDao, private val cipher: FieldCipher) : ScriptStore {
    // A script whose words cannot be opened (key lost) is hidden rather than shown wrongly.
    // The first read in a process seeds the two defaults, so the dialer and the tools never meet an empty list.
    private val seeded = java.util.concurrent.atomic.AtomicBoolean(false)

    override val scripts: Flow<List<CallScript>> =
        dao.observeAll().onStart { seedOnce() }.map { rows -> rows.mapNotNull(::open) }

    override suspend fun findByName(name: String): CallScript? {
        seedOnce()
        return dao.findByName(name.trim())?.let(::open)
    }

    private suspend fun seedOnce() {
        if (seeded.compareAndSet(false, true)) seedDefaults()
    }

    override suspend fun save(script: CallScript) {
        val text = cipher.encrypt(script.text, context("text", script.id)).getOrNull() ?: return
        val prompt = cipher.encrypt(script.prompt, context("prompt", script.id)).getOrNull() ?: return
        dao.upsert(CallScriptEntity(script.id, script.name.trim(), text, script.useModel, prompt))
    }

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun seedDefaults() {
        if (dao.count() > 0) return
        DEFAULT_SCRIPTS.forEach { (name, text) -> save(CallScript(scriptId(name), name, text)) }
    }

    private fun open(row: CallScriptEntity): CallScript? {
        val text = cipher.decrypt(row.encryptedText, context("text", row.id)).getOrNull()
        val prompt = cipher.decrypt(row.encryptedPrompt, context("prompt", row.id)).getOrNull()
        return if (text != null && prompt != null) CallScript(row.id, row.name, text, row.useModel, prompt) else null
    }

    private fun context(field: String, id: String) = "call_scripts.$field:$id"
}

class RoomTranscriptStore(private val dao: CallTranscriptDao, private val cipher: FieldCipher) : TranscriptStore {
    override val transcripts: Flow<List<CallTranscript>> =
        dao.observeAll().map { rows -> rows.mapNotNull(::open) }

    override suspend fun save(transcript: CallTranscript) {
        val sealed = cipher.encrypt(TranscriptJson.encode(transcript), context(transcript.id)).getOrNull() ?: return
        dao.upsert(CallTranscriptEntity(transcript.id, transcript.startedAtMillis, sealed))
    }

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun deleteAll() = dao.deleteAll()

    private fun open(row: CallTranscriptEntity): CallTranscript? =
        cipher.decrypt(row.encryptedBody, context(row.id)).getOrNull()?.let(TranscriptJson::decode)

    private fun context(id: String) = "call_transcripts.body:$id"
}
