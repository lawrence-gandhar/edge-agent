package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolResult
import java.time.Duration

/** One declared argument. The spec drives both the JSON schema and the validation, so they can never disagree. */
sealed interface ToolParam {
    val name: String
    val description: String
    val required: Boolean

    /**
     * [isTarget] marks text that names what will be acted on (a button label); it is checked against the
     * sensitive-word list when the risk is classified.
     */
    data class Text(
        override val name: String,
        override val description: String,
        override val required: Boolean = true,
        val maxLength: Int = DEFAULT_MAX_LENGTH,
        val pattern: Regex? = null,
        val isTarget: Boolean = false,
    ) : ToolParam

    data class Whole(
        override val name: String,
        override val description: String,
        val min: Int,
        val max: Int,
        override val required: Boolean = true,
    ) : ToolParam

    data class Flag(
        override val name: String,
        override val description: String,
        override val required: Boolean = true,
    ) : ToolParam

    data class Choice(
        override val name: String,
        override val description: String,
        val values: List<String>,
        override val required: Boolean = true,
    ) : ToolParam

    companion object {
        const val DEFAULT_MAX_LENGTH = 1_000
    }
}

data class ToolSpec(
    val parameters: List<ToolParam>,
    val baseRisk: RiskLevel,
    val requiredCapabilities: Set<Capability>,
    val timeout: Duration,
    val idempotent: Boolean,
    val sideEffect: SideEffect,
)

/**
 * A tool the security pipeline can run. [execute] is called by `ToolExecutor` only (Konsist enforces that no other
 * production code calls it). [ValidatedArgs] can only be created by the validator, so a tool never sees arguments
 * that were not checked. [approved] is true only when the pipeline spent a valid human approval for this exact call.
 */
interface AgentTool {
    val name: String
    val description: String
    val spec: ToolSpec

    suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult

    /** What the person sees when asked to approve this call. Tools whose calls need approval should override it. */
    fun summarize(arguments: ValidatedArgs): String = ToolSummaryFormatter.generic(name, arguments)
}

/** Which tools a caller may use. Deny by default: an agent gets [Only] its own list, never [All]. */
sealed interface ToolAccess {
    fun permits(toolName: String): Boolean

    data object All : ToolAccess {
        override fun permits(toolName: String): Boolean = true
    }

    data class Only(val names: Set<String>) : ToolAccess {
        override fun permits(toolName: String): Boolean = toolName in names
    }
}

data class ToolPrincipal(val taskId: String, val agentId: String, val access: ToolAccess)

val STANDARD_TOOL_TIMEOUT: Duration = Duration.ofSeconds(15)
