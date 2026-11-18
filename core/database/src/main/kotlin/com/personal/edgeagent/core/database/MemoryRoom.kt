package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.memory.ConversationStore
import com.personal.edgeagent.domain.memory.ConversationTurn
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryItem
import com.personal.edgeagent.domain.memory.MemoryItemStore

private const val TAG_SEPARATOR = ","

/** A remembered fact. The content is ciphertext; the tags stay plain so they can be filtered. */
@Entity(tableName = "memory_items", indices = [Index("createdAtMillis")])
data class MemoryItemEntity(
    @PrimaryKey val id: String,
    val encryptedContent: String,
    /** Tags joined with commas and wrapped in commas (",a,b,"), so a tag is found with one LIKE. */
    val tags: String,
    val intent: String,
    val createdAtMillis: Long,
    val sizeBytes: Int,
)

@Entity(tableName = "conversation_turns", indices = [Index("sessionId", "atMillis")])
data class ConversationTurnEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val encryptedText: String,
    val atMillis: Long,
    val sizeBytes: Int,
)

@Dao
interface MemoryItemDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MemoryItemEntity)

    @Query("SELECT * FROM memory_items ORDER BY createdAtMillis DESC, id LIMIT :limit")
    suspend fun recent(limit: Int): List<MemoryItemEntity>

    @Query("SELECT * FROM memory_items WHERE tags LIKE :pattern ESCAPE '\\' ORDER BY createdAtMillis DESC LIMIT :limit")
    suspend fun withTag(pattern: String, limit: Int): List<MemoryItemEntity>

    @Query("DELETE FROM memory_items WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM memory_items")
    suspend fun deleteAll()

    @Query("DELETE FROM memory_items WHERE createdAtMillis < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM memory_items")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM memory_items")
    suspend fun sizeBytes(): Long
}

@Dao
interface ConversationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConversationTurnEntity)

    @Query("SELECT * FROM conversation_turns WHERE sessionId = :sessionId ORDER BY atMillis DESC, id LIMIT :limit")
    suspend fun recent(sessionId: String, limit: Int): List<ConversationTurnEntity>

    @Query("SELECT * FROM conversation_turns ORDER BY atMillis DESC, id LIMIT :limit")
    suspend fun all(limit: Int): List<ConversationTurnEntity>

    @Query("DELETE FROM conversation_turns WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM conversation_turns")
    suspend fun deleteAll()

    @Query("DELETE FROM conversation_turns WHERE atMillis < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM conversation_turns")
    suspend fun count(): Int

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM conversation_turns")
    suspend fun sizeBytes(): Long

    @Query(
        "DELETE FROM conversation_turns WHERE sessionId = :sessionId AND id NOT IN " +
            "(SELECT id FROM conversation_turns WHERE sessionId = :sessionId ORDER BY atMillis DESC, id LIMIT :keep)",
    )
    suspend fun trim(sessionId: String, keep: Int)
}

/** Opens a list of rows, stopping at the first one that cannot be decrypted. */
private fun <R, T> List<R>.openAll(open: (R) -> AppResult<T>): AppResult<List<T>> {
    val opened = map(open)
    val failure = opened.firstOrNull { it is AppResult.Failure }
    return failure as? AppResult.Failure ?: AppResult.Success(opened.map { (it as AppResult.Success).value })
}

private fun escapeLike(tag: String) = tag.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

class RoomMemoryItemStore(private val dao: MemoryItemDao, private val cipher: FieldCipher) : MemoryItemStore {
    override suspend fun insert(item: MemoryItem): AppResult<Unit> =
        cipher.encrypt(item.content, context(item.id)).map { sealed ->
            val tags = item.tags.sorted().joinToString(TAG_SEPARATOR, TAG_SEPARATOR, TAG_SEPARATOR)
            dao.insert(
                MemoryItemEntity(
                    item.id, sealed, tags, item.intent.name, item.createdAtMillis, item.content.toByteArray().size,
                ),
            )
        }

    override suspend fun recent(limit: Int): AppResult<List<MemoryItem>> = dao.recent(limit).openAll(::open)

    override suspend fun withTag(tag: String, limit: Int): AppResult<List<MemoryItem>> =
        dao.withTag("%$TAG_SEPARATOR${escapeLike(tag)}$TAG_SEPARATOR%", limit).openAll(::open)

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int = dao.deleteOlderThan(cutoffMillis)

    override suspend fun count(): Int = dao.count()

    override suspend fun sizeBytes(): Long = dao.sizeBytes()

    private fun open(row: MemoryItemEntity): AppResult<MemoryItem> =
        cipher.decrypt(row.encryptedContent, context(row.id)).map {
            MemoryItem(
                row.id, it, row.tags.split(TAG_SEPARATOR).filter(String::isNotEmpty).toSet(),
                MemoryIntent.valueOf(row.intent), row.createdAtMillis,
            )
        }

    private fun context(id: String) = "memory_items.content:$id"
}

class RoomConversationStore(private val dao: ConversationDao, private val cipher: FieldCipher) : ConversationStore {
    override suspend fun append(turn: ConversationTurn): AppResult<Unit> =
        cipher.encrypt(turn.text, context(turn.id)).andThen { sealed ->
            dao.insert(
                ConversationTurnEntity(
                    turn.id, turn.sessionId, turn.role, sealed, turn.atMillis, turn.text.toByteArray().size,
                ),
            )
            AppResult.Success(Unit)
        }

    override suspend fun recent(sessionId: String, limit: Int): AppResult<List<ConversationTurn>> =
        dao.recent(sessionId, limit).openAll(::open)

    override suspend fun all(limit: Int): AppResult<List<ConversationTurn>> = dao.all(limit).openAll(::open)

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int = dao.deleteOlderThan(cutoffMillis)

    override suspend fun count(): Int = dao.count()

    override suspend fun sizeBytes(): Long = dao.sizeBytes()

    override suspend fun trim(sessionId: String, keep: Int) = dao.trim(sessionId, keep)

    private fun open(row: ConversationTurnEntity): AppResult<ConversationTurn> =
        cipher.decrypt(row.encryptedText, context(row.id)).map {
            ConversationTurn(row.id, row.sessionId, row.role, it, row.atMillis)
        }

    private fun context(id: String) = "conversation_turns.text:$id"
}
