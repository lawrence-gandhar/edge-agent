package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Metadata about an imported voice bundle. The files stay in a folder; only where it is and its hash live here. */
@Entity(tableName = "voice_assets")
data class VoiceAssetEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val kind: String,
    val language: String,
    val version: String,
    val licence: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
)

@Dao
interface VoiceAssetDao {
    @Query("SELECT * FROM voice_assets ORDER BY kind, displayName")
    fun observeAll(): Flow<List<VoiceAssetEntity>>

    @Query("SELECT * FROM voice_assets WHERE id = :id")
    suspend fun find(id: String): VoiceAssetEntity?

    @Upsert
    suspend fun upsert(entity: VoiceAssetEntity)

    @Query("DELETE FROM voice_assets WHERE id = :id")
    suspend fun delete(id: String)
}

class RoomVoiceAssetStore(private val dao: VoiceAssetDao) : VoiceAssetStore {
    override fun observeAll(): Flow<List<VoiceAssetDescriptor>> =
        dao.observeAll().map { rows -> rows.mapNotNull { it.toAsset() } }

    override suspend fun find(id: String): VoiceAssetDescriptor? = dao.find(id)?.toAsset()

    override suspend fun upsert(asset: VoiceAssetDescriptor) = dao.upsert(asset.toEntity())

    override suspend fun delete(id: String) = dao.delete(id)

    private fun VoiceAssetDescriptor.toEntity() =
        VoiceAssetEntity(id, displayName, kind.name, language, version, licence, path, sizeBytes, sha256)

    /** A row whose kind this version does not know (a newer app wrote it) is skipped, not shown wrongly. */
    private fun VoiceAssetEntity.toAsset(): VoiceAssetDescriptor? {
        val parsed = VoiceAssetKind.entries.firstOrNull { it.name == kind } ?: return null
        return VoiceAssetDescriptor(id, displayName, parsed, language, version, licence, path, sizeBytes, sha256)
    }
}
