package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentConfigStore
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentManagement
import com.personal.edgeagent.domain.agent.AgentSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The effective settings of one agent right now. Agents read it on every run, so a change applies to the next run. */
interface AgentSettingsLookup {
    fun settingFor(agentId: String): AgentSetting
    fun all(): List<AgentSetting>
}

/**
 * The one place settings are merged and changed. A person can only narrow what a descriptor allows, and the
 * limits on concurrency are enforced here so no caller can store a value the runtime would have to second-guess.
 */
class AgentSettingsRepository(
    private val descriptors: List<AgentDescriptor>,
    private val store: AgentConfigStore,
    scope: CoroutineScope,
    override val adapters: List<AdapterInfo>,
) : AgentManagement, AgentSettingsLookup {
    /**
     * What every run reads. A change is applied here as soon as it is saved, so the very next request sees it; the
     * store's own updates keep this in step with anything written elsewhere.
     */
    private val configs = MutableStateFlow<Map<String, AgentConfig>>(emptyMap())

    init {
        scope.launch { store.observeAll().collect { list -> configs.value = list.associateBy { it.agentId } } }
    }

    override val agents: Flow<List<AgentSetting>> = configs.map { saved ->
        descriptors.map { AgentSetting(it, saved[it.id] ?: defaultConfig(it)) }
    }

    override fun all(): List<AgentSetting> = descriptors.map { settingFor(it.id) }

    override fun settingFor(agentId: String): AgentSetting {
        val descriptor = descriptors.first { it.id == agentId }
        return AgentSetting(descriptor, configs.value[agentId] ?: defaultConfig(descriptor))
    }

    override suspend fun setEnabled(agentId: String, enabled: Boolean) = change(agentId) { it.copy(enabled = enabled) }

    override suspend fun setPrompt(agentId: String, prompt: String?) =
        change(agentId) { it.copy(promptOverride = prompt?.trim()?.takeIf(String::isNotEmpty)) }

    override suspend fun setTools(agentId: String, toolNames: Set<String>?) = change(agentId) {
        it.copy(toolNames = toolNames?.intersect(settingFor(agentId).descriptor.allowedTools))
    }

    override suspend fun setConcurrency(agentId: String, maxConcurrency: Int) =
        change(agentId) { it.copy(maxConcurrency = maxConcurrency.coerceIn(MIN_CONCURRENCY, MAX_CONCURRENCY)) }

    override suspend fun setAdapter(agentId: String, adapterId: String?) {
        val usable = adapters.firstOrNull { it.id == adapterId }?.usable ?: (adapterId == null)
        if (usable) change(agentId) { it.copy(adapterId = adapterId) }
    }

    /** The tools a task of this agent may use: its granted set, or nothing for an agent with no settings. */
    fun toolsOf(agentId: String): Set<String> =
        descriptors.firstOrNull { it.id == agentId }?.let { settingFor(agentId).tools } ?: emptySet()

    private suspend fun change(agentId: String, edit: (AgentConfig) -> AgentConfig) {
        val updated = edit(settingFor(agentId).config)
        store.save(updated)
        configs.update { it + (agentId to updated) }
    }

    private fun defaultConfig(descriptor: AgentDescriptor) =
        AgentConfig(descriptor.id, enabled = descriptor.enabledByDefault)

    companion object {
        const val MIN_CONCURRENCY = 1
        const val MAX_CONCURRENCY = 4
    }
}

/**
 * Agents the engine may start: only ones that exist and are switched on. A plan that names a disabled agent is
 * invalid, exactly like one that names an agent that does not exist.
 */
class SpecialistCatalog(
    private val agents: List<Agent>,
    private val settings: AgentSettingsLookup,
) : AgentCatalog {
    override fun find(agentId: String): Agent? =
        agents.firstOrNull { it.id == agentId }?.takeIf { settings.settingFor(agentId).config.enabled }
}

/** Asks each catalog in turn, so scripted demo agents and real ones can share one engine. */
class CompositeCatalog(private val catalogs: List<AgentCatalog>) : AgentCatalog {
    override fun find(agentId: String): Agent? = catalogs.firstNotNullOfOrNull { it.find(agentId) }
}
