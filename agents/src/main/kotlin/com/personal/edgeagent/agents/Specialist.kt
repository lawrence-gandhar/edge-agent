package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext

/**
 * What every real agent shares: its settings are read at the start of each run, it runs under its own per-agent
 * concurrency limit, and its tools come from the engine's per-task invoker, which can reach only the tools the agent
 * is currently granted and which the engine records so it never repeats a node that may already have acted.
 */
abstract class Specialist(
    protected val kit: SpecialistKit,
    val descriptor: AgentDescriptor,
) : Agent {
    final override val id: String get() = descriptor.id

    final override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        val setting = kit.settings.settingFor(id)
        return kit.limiter.limited(id, setting.config.maxConcurrency) {
            execute(input, SpecialistRun(setting, context.tools, context, kit.approvals, kit.ids.newId()))
        }
    }

    protected abstract suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome
}
