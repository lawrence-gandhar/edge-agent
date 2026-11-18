package com.personal.edgeagent.debug

import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalResolver
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.domain.state.LiveStateSource
import com.personal.edgeagent.domain.state.StateLab
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.execution.state.SharedStateManager
import com.personal.edgeagent.tools.registry.ToolRegistry
import com.personal.edgeagent.domain.tools.AccessibilityAutomation
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.AppActions
import com.personal.edgeagent.domain.tools.NotificationActions
import com.personal.edgeagent.domain.tools.NotificationTools
import com.personal.edgeagent.domain.tools.SystemControl
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Debug-only access to the real, injected tool instances so instrumented tests exercise exactly what the app uses
 * (real services, real Hilt graph, no test doubles).
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ToolsEntryPoint {
    fun accessibility(): AccessibilityAutomation
    fun accessibilityConnection(): ConnectedService<AccessibilityGateway>
    fun appActions(): AppActions
    fun notifications(): NotificationTools
    fun notificationConnection(): ConnectedService<NotificationActions>
    fun systemControl(): SystemControl
    fun settings(): SettingsRepository

    // The security pipeline, as the Tool Testing screen sees it. The resolver lets a device test play the person.
    fun toolInvoker(): ToolInvoker
    fun toolRegistry(): ToolRegistry
    fun approvalRequester(): ApprovalRequester
    fun approvalResolver(): ApprovalResolver
    fun auditHistory(): AuditHistory
    fun toolJournal(): ToolJournal
    fun fieldCipher(): FieldCipher

    // Shared state (Phase 4).
    fun sharedStateManager(): SharedStateManager
    fun liveState(): LiveStateSource
    fun stateLab(): StateLab

    // The execution engine and its scripted agents (Phase 5).
    fun executionEngine(): com.personal.edgeagent.domain.agent.ExecutionEngine
    fun executionMonitor(): com.personal.edgeagent.domain.agent.ExecutionMonitor
    fun scenarioRunner(): com.personal.edgeagent.domain.agent.ScenarioRunner
    fun taskStore(): com.personal.edgeagent.domain.state.TaskStore

    // On-device inference (Phase 6).
    fun modelManagement(): com.personal.edgeagent.domain.models.ModelManagement
    fun modelStore(): com.personal.edgeagent.domain.models.ModelStore
    fun modelManager(): com.personal.edgeagent.ai.runtime.ModelManager
    fun inferenceGateway(): com.personal.edgeagent.ai.runtime.InferenceGateway
    fun toolCallLoop(): com.personal.edgeagent.ai.runtime.ToolCallLoop

    @com.personal.edgeagent.di.ModelTools
    fun modelToolInvoker(): ToolInvoker
    fun geminiNanoProvider(): com.personal.edgeagent.ai.gemini.GeminiNanoProvider
    fun deviceCapabilities(): com.personal.edgeagent.domain.DeviceCapabilityManager

    // Agents (Phase 7): the supervisor, the settings behind Agent Management, and the runtime adapters.
    fun agentSupervisor(): com.personal.edgeagent.domain.agent.AgentSupervisor
    fun agentManagement(): com.personal.edgeagent.domain.agent.AgentManagement
    fun agentSettings(): com.personal.edgeagent.agents.AgentSettingsRepository
    fun agentConfigStore(): com.personal.edgeagent.domain.agent.AgentConfigStore
    fun runtimeAdapters(): com.personal.edgeagent.di.RuntimeAdapters
    fun capabilityGate(): com.personal.edgeagent.domain.agent.CapabilityGate
    fun idGenerator(): com.personal.edgeagent.core.common.IdGenerator

    // Server mode (Phase 17): the real controller and the mode-selected speech the app itself uses.
    fun inferenceModeController(): com.personal.edgeagent.domain.inference.InferenceModeController
    fun speechToText(): com.personal.edgeagent.domain.voice.SpeechToText
    fun speechSynthesizer(): com.personal.edgeagent.domain.voice.SpeechSynthesizer

    // Voice (Phase 14): the session the app itself uses, so a debug broadcast can make it speak.
    fun voiceSession(): com.personal.edgeagent.domain.voice.VoiceSessionController

    // Workflows, memory and recovery (Phase 8).
    fun workflowManager(): com.personal.edgeagent.domain.workflow.WorkflowManager
    fun workflowRepository(): com.personal.edgeagent.domain.workflow.WorkflowRepository
    fun workflowRunStore(): com.personal.edgeagent.domain.workflow.WorkflowRunStore
    fun recovery(): com.personal.edgeagent.domain.recovery.Recovery
    fun processIdentity(): com.personal.edgeagent.domain.recovery.ProcessIdentity
    fun memoryManager(): com.personal.edgeagent.domain.memory.MemoryManager
    fun memoryReader(): com.personal.edgeagent.execution.memory.MemoryReader
    fun memoryWriter(): com.personal.edgeagent.execution.memory.MemoryWriter
    fun conversationStore(): com.personal.edgeagent.domain.memory.ConversationStore
    fun artifactStore(): com.personal.edgeagent.domain.state.ArtifactStore
    fun toolEffects(): com.personal.edgeagent.domain.agent.ToolEffects

    // Background and resources (Phase 9).
    fun resourceMonitor(): com.personal.edgeagent.domain.resource.ResourceMonitor
    fun resourceBudgets(): com.personal.edgeagent.domain.resource.ResourceBudgets
    fun agentScheduler(): com.personal.edgeagent.execution.resource.AgentScheduler
    fun foregroundCoordinator(): com.personal.edgeagent.background.ForegroundCoordinator
    fun backgroundScheduling(): com.personal.edgeagent.domain.resource.BackgroundScheduling
    fun bootRecoverySwitch(): com.personal.edgeagent.background.BootRecoverySwitch
    fun workerDependencies(): com.personal.edgeagent.background.WorkerDependencies
    fun inferenceScheduler(): com.personal.edgeagent.ai.runtime.InferenceScheduler
    fun settingsRepository(): com.personal.edgeagent.domain.SettingsRepository
    fun voiceAssetManagement(): com.personal.edgeagent.domain.voice.VoiceAssetManagement
}
