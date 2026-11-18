package com.personal.edgeagent.workflow

import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ValidatedArgs
import com.personal.edgeagent.workflow.DEMO_MARKER_TOOL
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val LABEL_MAX = 40

/**
 * `demo.marker`: records a label and nothing else. It exists so the Recovery Demo has an action that is not safe to
 * repeat (it is marked so) without changing anything on the phone. Only the demo step agent is granted it; the
 * executor still audits every call and refuses a second call with the same key.
 */
class DemoMarkerTool : AgentTool {
    override val name = DEMO_MARKER_TOOL
    override val description = "Records a label for the recovery demo. Changes nothing on the phone."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Text("label", "A short label", maxLength = LABEL_MAX, pattern = Regex("[A-Za-z0-9 _.-]+")),
        ),
        baseRisk = RiskLevel.LOW,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.NONE,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResult.Success(JsonObject(mapOf("recorded" to JsonPrimitive(arguments.string("label")))))
}

@Module
@InstallIn(SingletonComponent::class)
object DemoToolModule {
    @Provides
    @ElementsIntoSet
    fun tools(): Set<AgentTool> = setOf(DemoMarkerTool())
}
