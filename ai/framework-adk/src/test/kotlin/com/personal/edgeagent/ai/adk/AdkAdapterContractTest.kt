package com.personal.edgeagent.ai.adk

import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.core.testing.AgentRuntimeAdapterContract

/** Google ADK driving the turn, against the same contract as the native loop. */
class AdkAdapterContractTest : AgentRuntimeAdapterContract() {
    override fun adapter(generator: InferenceGenerator): AgentRuntimeAdapter = AdkRuntimeAdapter(generator)
}
