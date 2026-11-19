package com.personal.edgeagent

import android.app.Application
import androidx.work.Configuration
import com.personal.edgeagent.ai.runtime.ModelResourceGuard
import com.personal.edgeagent.voice.BundledVoiceModels
import com.personal.edgeagent.voice.runtime.VoiceResourceGuard
import com.personal.edgeagent.appupdate.UpdateScheduling
import com.personal.edgeagent.background.AgentWorkerFactory
import com.personal.edgeagent.background.BackgroundEntryPoint
import com.personal.edgeagent.background.BootRecoverySwitch
import com.personal.edgeagent.background.ForegroundCoordinator
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.resource.BackgroundScheduling
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.personal.edgeagent.di.ApplicationScope
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.recovery.Recovery
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import com.personal.edgeagent.workflow.BuiltInWorkflows
import com.personal.edgeagent.domain.state.LiveStateSource
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Application entry point; owns the Hilt dependency graph. */
@HiltAndroidApp
class AgentApplication : Application(), Configuration.Provider {
    // Lazy, so the database and approval classes are built on the background scope, never on the main thread.
    @Inject
    lateinit var approvals: Lazy<ApprovalRequester>

    @Inject
    lateinit var liveState: Lazy<LiveStateSource>

    @Inject
    lateinit var recovery: Lazy<Recovery>

    @Inject
    lateinit var workflows: Lazy<WorkflowRepository>

    @Inject
    lateinit var memory: Lazy<MemoryManager>

    @Inject
    lateinit var foreground: Lazy<ForegroundCoordinator>

    @Inject
    lateinit var modelGuard: Lazy<ModelResourceGuard>

    @Inject
    lateinit var voiceGuard: Lazy<VoiceResourceGuard>

    @Inject
    lateinit var scheduling: Lazy<BackgroundScheduling>

    @Inject
    lateinit var bootSwitch: Lazy<BootRecoverySwitch>

    @Inject
    lateinit var settings: Lazy<SettingsRepository>

    @Inject
    lateinit var updateScheduling: Lazy<UpdateScheduling>

    @Inject
    lateinit var bundledVoice: Lazy<BundledVoiceModels>

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    /**
     * Work is started on demand, not by the start-up library, because the workers need the app's graph and the library
     * would start before the graph exists (the manifest removes its initializer).
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(AgentWorkerFactory { entryPoint().workerDependencies() })
            .build()

    private fun entryPoint() = EntryPointAccessors.fromApplication(this, BackgroundEntryPoint::class.java)

    override fun onCreate() {
        super.onCreate()
        // Nothing that was waiting for a person may stay valid across a process restart (docs/APPROVAL_ENGINE.md).
        // The live view of shared state is rebuilt from the database, so nothing depends on process lifetime.
        scope.launch {
            // Before anything can run: the budget applies to the model, and the service follows the work.
            modelGuard.get()
            voiceGuard.get()
            foreground.get().start()
            followBootRecoverySetting()
            followUpdateCheckSetting()
            scheduling.get().scheduleRetention()
            approvals.get().expireAllPending()
            liveState.get().rebuildFromPersistence()
            // Built-in workflows are stored once; then work an earlier run of the app left half done is picked up.
            BuiltInWorkflows.all.filter { workflows.get().find(it.id) == null }.forEach { workflows.get().save(it) }
            recovery.get().recover()
            memory.get().applyRetention()
            bundledVoice.get().install()
        }
    }

    /** The daily update check is scheduled only while the person has it on and has agreed to the host (ADR-051). */
    private fun followUpdateCheckSetting() {
        scope.launch {
            settings.get().settings.map { it.update.checkDaily && it.update.isConsented }.distinctUntilChanged()
                .collect { updateScheduling.get().apply(it) }
        }
    }

    /** The boot receiver is on only while the person wants it; the setting is the one source of that. */
    private fun followBootRecoverySetting() {
        scope.launch {
            settings.get().settings.map { it.recoverOnBoot }.distinctUntilChanged()
                .collect { bootSwitch.get().apply(it) }
        }
    }
}
