package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.security.StandingApprovals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What may never be remembered: a person decides each of these every time (money, deleting). */
private val NEVER_REMEMBERED = setOf(SideEffect.DESTRUCTIVE, SideEffect.FINANCIAL)

/**
 * "Always allow" kept in the settings store (ADR-055). The kind of an action is the tool name, plus the label of the
 * control it acts on when the tool has one, so "always allow Send" never also allows "Delete".
 */
class SettingsStandingApprovals(
    private val registry: ToolRegistry,
    private val settings: SettingsRepository,
) : StandingApprovals {
    override val remembered: Flow<List<String>> = settings.settings.map { it.standingApprovals.sorted() }

    override suspend fun covers(toolName: String, argsJson: String): Boolean {
        val key = keyOf(toolName, argsJson) ?: return false
        return key in settings.settings.first().standingApprovals
    }

    override suspend fun remember(toolName: String, argsJson: String): Boolean {
        val key = keyOf(toolName, argsJson) ?: return false
        settings.update { it.copy(standingApprovals = it.standingApprovals + key) }
        return true
    }

    override suspend fun forget(key: String) {
        settings.update { it.copy(standingApprovals = it.standingApprovals - key) }
    }

    private fun keyOf(toolName: String, argsJson: String): String? {
        val tool = registry.find(toolName)?.takeIf { it.spec.sideEffect !in NEVER_REMEMBERED } ?: return null
        val args = runCatching { Json.parseToJsonElement(argsJson) as? JsonObject }.getOrNull()
        val target = tool.spec.parameters.filterIsInstance<ToolParam.Text>().filter { it.isTarget }
            .mapNotNull { (args?.get(it.name) as? JsonPrimitive)?.contentOrNull }
            .joinToString(",").trim().lowercase()
        return if (target.isEmpty()) toolName else "$toolName|$target"
    }
}
