package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentConfigStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val SEPARATOR = ","

/** What the person changed about one agent. Only the settings live here; what an agent is stays in code. */
@Entity(tableName = "agent_configs")
data class AgentConfigEntity(
    @PrimaryKey val agentId: String,
    val enabled: Boolean,
    val promptOverride: String?,
    /** Comma-separated tool names, or null for "everything the agent is allowed". Tool names contain no comma. */
    val toolNames: String?,
    val maxConcurrency: Int,
    val adapterId: String?,
)

@Dao
interface AgentConfigDao {
    @Query("SELECT * FROM agent_configs")
    fun observeAll(): Flow<List<AgentConfigEntity>>

    @Upsert
    suspend fun upsert(entity: AgentConfigEntity)
}

class RoomAgentConfigStore(private val dao: AgentConfigDao) : AgentConfigStore {
    override fun observeAll(): Flow<List<AgentConfig>> = dao.observeAll().map { rows -> rows.map { it.toConfig() } }

    override suspend fun save(config: AgentConfig) = dao.upsert(config.toEntity())

    private fun AgentConfigEntity.toConfig() = AgentConfig(
        agentId = agentId,
        enabled = enabled,
        promptOverride = promptOverride,
        toolNames = toolNames?.split(SEPARATOR)?.filter(String::isNotEmpty)?.toSet(),
        maxConcurrency = maxConcurrency,
        adapterId = adapterId,
    )

    private fun AgentConfig.toEntity() = AgentConfigEntity(
        agentId, enabled, promptOverride, toolNames?.sorted()?.joinToString(SEPARATOR), maxConcurrency, adapterId,
    )
}
