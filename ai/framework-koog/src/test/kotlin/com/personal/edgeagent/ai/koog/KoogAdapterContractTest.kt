package com.personal.edgeagent.ai.koog

import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.core.testing.AgentRuntimeAdapterContract

/** JetBrains Koog driving the turn, against the same contract as the native loop and ADK. */
class KoogAdapterContractTest : AgentRuntimeAdapterContract() {
    override fun adapter(generator: InferenceGenerator): AgentRuntimeAdapter = KoogRuntimeAdapter(generator)
}
