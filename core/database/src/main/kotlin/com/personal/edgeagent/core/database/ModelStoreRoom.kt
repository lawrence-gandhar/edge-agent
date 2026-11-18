package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Metadata about an imported model file. The weights stay in a file; only where it is and its hash live here. */
@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val providerId: String,
)

@Dao
interface ModelDao {
    @Query("SELECT * FROM models ORDER BY displayName")
    fun observeAll(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE id = :id")
    suspend fun find(id: String): ModelEntity?

    @Upsert
    suspend fun upsert(entity: ModelEntity)

    @Query("DELETE FROM models WHERE id = :id")
    suspend fun delete(id: String)
}

class RoomModelStore(private val dao: ModelDao) : ModelStore {
    override fun observeAll(): Flow<List<ModelDescriptor>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    override suspend fun find(id: String): ModelDescriptor? = dao.find(id)?.toModel()

    override suspend fun upsert(model: ModelDescriptor) = dao.upsert(
        ModelEntity(model.id, model.displayName, model.path, model.sizeBytes, model.sha256, model.providerId),
    )

    override suspend fun delete(id: String) = dao.delete(id)

    private fun ModelEntity.toModel() = ModelDescriptor(id, displayName, path, sizeBytes, sha256, providerId)
}
