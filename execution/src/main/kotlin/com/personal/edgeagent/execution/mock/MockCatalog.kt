package com.personal.edgeagent.execution.mock

import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog

/** An [AgentCatalog] over a fixed set of agents. */
class FixedAgentCatalog(agents: List<Agent>) : AgentCatalog {
    private val byId = agents.associateBy { it.id }

    override fun find(agentId: String): Agent? = byId[agentId]
}

/** The scripted agents every Phase 5 test and the Engine Demo use: no model, no randomness, fully repeatable. */
object MockCatalog {
    fun standard(probe: ConcurrencyProbe): AgentCatalog = FixedAgentCatalog(
        listOf(
            FastAgent(probe = probe),
            SlowAgent(probe),
            FailingAgent(probe),
            HangingAgent(probe),
            EchoAgent(probe),
            StateWriterAgent(probe),
            DelegatingAgent(probe),
            ToolCallingMockAgent(probe),
        ),
    )
}
