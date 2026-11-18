package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.testing.AgentRuntimeAdapterContract

/** The reference adapter against the shared adapter contract. */
class NativeAdapterContractTest : AgentRuntimeAdapterContract() {
    override fun adapter(generator: InferenceGenerator): AgentRuntimeAdapter = NativeRuntimeAdapter(generator)
}
