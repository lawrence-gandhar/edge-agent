package com.personal.edgeagent.di

import android.os.Build
import com.personal.edgeagent.ai.gemini.GeminiNanoProvider
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.capability.PredicateProbe
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.models.ModelStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.flow.first

private val RUNTIME_ABIS = setOf("arm64-v8a", "x86_64")

/** The three capabilities the supervisor checks before planning work that needs a model (spec section 15). */
@Module
@InstallIn(SingletonComponent::class)
object InferenceProbesModule {
    @Provides @IntoSet
    fun geminiNanoProbe(nano: GeminiNanoProvider): CapabilityProbe = object : CapabilityProbe {
        override val capability = Capability.GEMINI_NANO

        override suspend fun probe(): CapabilityState = when (val a = nano.probe()) {
            is ProviderAvailability.Available -> CapabilityState.Available
            is ProviderAvailability.NeedsModel -> CapabilityState.Unavailable(a.reason)
            is ProviderAvailability.Unavailable -> CapabilityState.Unavailable(a.reason)
        }
    }

    @Provides @IntoSet
    fun localRuntimeProbe(): CapabilityProbe =
        PredicateProbe(Capability.LOCAL_MODEL_RUNTIME, "Local models need a 64-bit (arm64 or x86_64) device") {
            Build.SUPPORTED_ABIS.any { it in RUNTIME_ABIS }
        }

    @Provides @IntoSet
    fun localModelInstalledProbe(store: ModelStore): CapabilityProbe = object : CapabilityProbe {
        override val capability = Capability.LOCAL_MODEL_INSTALLED

        override suspend fun probe(): CapabilityState =
            if (store.observeAll().first().isNotEmpty()) {
                CapabilityState.Available
            } else {
                CapabilityState.Unavailable("No model imported yet")
            }
    }
}
