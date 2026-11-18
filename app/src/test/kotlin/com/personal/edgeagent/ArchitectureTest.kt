package com.personal.edgeagent

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

private val TOOL_MODULES = listOf("accessibility", "appactions", "notifications", "systemcontrol")
private val FRAMEWORK_MODULES = listOf("ai/framework-adk", "ai/framework-koog")
private val AI_MODULES = listOf("ai/runtime", "ai/provider-litert", "ai/provider-gemini") + FRAMEWORK_MODULES

/** Layer rules from docs/ARCHITECTURE.md section 4 that apply to the modules that exist today. */
class ArchitectureTest {
    @Test
    fun everySourceLivesUnderTheBasePackage() {
        productionFiles.assertTrue { it.packagee?.name?.startsWith("com.personal.edgeagent") == true }
    }

    @Test
    fun scansTheModulesWeAssertOn() {
        val modules = listOf(
            "domain", "core/common", "core/security", "presentation", "core/platform", "tools/registry", "execution",
            "agents", "workflow",
        ) + AI_MODULES +
            TOOL_MODULES.map { "tools/$it" }
        modules.forEach { module ->
            check(filesIn(module).isNotEmpty()) { "No sources found for $module; the rule would pass vacuously" }
        }
    }

    @Test
    fun domainCommonAndSecurityHaveNoAndroidDependencies() {
        (filesIn("domain") + filesIn("core/common") + filesIn("core/security") + filesIn("tools/registry") +
            filesIn("execution"))
            .assertNoImportStartingWith("android.", "androidx.")
    }

    @Test
    fun toolModulesNeverDependOnEachOther() {
        TOOL_MODULES.forEach { module ->
            val others = TOOL_MODULES.filter { it != module }.map { "com.personal.edgeagent.tools.$it" }
            filesIn("tools/$module").assertNoImportStartingWith(*others.toTypedArray())
        }
    }

    @Test
    fun toolModulesDoNotTouchPersistenceOrThePresentationLayer() {
        TOOL_MODULES.flatMap { filesIn("tools/$it") }.assertNoImportStartingWith(
            "com.personal.edgeagent.core.database",
            "com.personal.edgeagent.core.datastore",
            "com.personal.edgeagent.presentation",
            "com.personal.edgeagent.capability",
            "com.personal.edgeagent.di",
        )
    }

    @Test
    fun presentationDependsOnDomainInterfacesOnly() {
        filesIn("presentation").assertNoImportStartingWith(
            "com.personal.edgeagent.core.platform",
            "com.personal.edgeagent.core.database",
            "com.personal.edgeagent.core.datastore",
            "com.personal.edgeagent.capability",
            "com.personal.edgeagent.di",
            "com.personal.edgeagent.tools",
        )
    }

    @Test
    fun nothingUsesGlobalScope() {
        productionFiles.assertNoImportStartingWith("kotlinx.coroutines.GlobalScope")
    }

    @Test
    fun theRegistryKnowsNoToolModuleAndNoPersistence() {
        filesIn("tools/registry").assertNoImportStartingWith(
            "com.personal.edgeagent.tools.accessibility",
            "com.personal.edgeagent.tools.appactions",
            "com.personal.edgeagent.tools.notifications",
            "com.personal.edgeagent.tools.systemcontrol",
            "com.personal.edgeagent.core.database",
            "com.personal.edgeagent.presentation",
        )
    }

    /** Anything that decides on a person's behalf must not be reachable from agent-facing code. */
    @Test
    fun onlyTheApprovalCentreCanResolveAnApproval() {
        val allowed = listOf(
            "com.personal.edgeagent.domain.security", // the declaration
            "com.personal.edgeagent.core.security", // the implementation
            "com.personal.edgeagent.core.testing", // the fake
            "com.personal.edgeagent.presentation.approvals", // the only consumer
            "com.personal.edgeagent.di", // the binding
            "com.personal.edgeagent.debug", // debug-only hook so device tests can play the person
        )
        productionFiles.filter { "ApprovalResolver" in it.text }.assertTrue { file ->
            allowed.any { file.packagee?.name?.startsWith(it) == true }
        }
    }

    /** `AgentTool.execute` is called by the executor only. Implementations declare it but never call it. */
    @Test
    fun onlyTheRegistryExecutesATool() {
        val outsideRegistry = productionFiles.filter { !it.normalizedPath.contains("/tools/registry/src/main/") }
        outsideRegistry.assertTrue { file -> !Regex("""\.execute\(""").containsMatchIn(file.text) }
    }

    /** The four facades can be used by tool modules (their implementations) and test helpers, nothing else. */
    @Test
    fun noScreenOrAgentCanCallAToolFacadeDirectly() {
        val facades = listOf("AccessibilityAutomation", "AppActions", "NotificationTools", "SystemControl")
            .map { "com.personal.edgeagent.domain.tools.$it" }
        val allowed = listOf(
            "com.personal.edgeagent.tools.", "com.personal.edgeagent.domain.tools",
            "com.personal.edgeagent.core.testing", "com.personal.edgeagent.debug",
        )
        productionFiles.filter { file -> file.imports.any { it.name in facades } }.assertTrue { file ->
            allowed.any { file.packagee?.name?.startsWith(it) == true }
        }
    }

    @Test
    fun theToolTestingScreenReachesToolsOnlyThroughTheInvoker() {
        val screen = productionFiles.filter { it.normalizedPath.contains("/presentation/tooltesting/") }
        check(screen.isNotEmpty()) { "Tool Testing sources not found" }
        screen.assertNoImportStartingWith(
            "com.personal.edgeagent.domain.tools.AccessibilityAutomation",
            "com.personal.edgeagent.domain.tools.AppActions",
            "com.personal.edgeagent.domain.tools.NotificationTools",
            "com.personal.edgeagent.domain.tools.SystemControl",
        )
    }

    /** State logic talks to storage only through domain interfaces, never to Room, tools or the UI. */
    @Test
    fun theExecutionModuleKnowsOnlyTheDomain() {
        filesIn("execution").assertNoImportStartingWith(
            "com.personal.edgeagent.core.database",
            "com.personal.edgeagent.core.datastore",
            "com.personal.edgeagent.core.platform",
            "com.personal.edgeagent.tools",
            "com.personal.edgeagent.presentation",
            "androidx.room",
        )
    }

    /** The engine runs any agent; it must not know the scripted ones, so real agents can replace them untouched. */
    @Test
    fun theEngineDoesNotKnowTheScriptedAgents() {
        filesIn("execution").filter { it.normalizedPath.contains("/execution/engine/") }
            .assertNoImportStartingWith("com.personal.edgeagent.execution.mock")
    }

    /** Each agent framework lives in its own adapter module, so swapping or removing one touches one module. */
    @Test
    fun eachAgentFrameworkIsUsedOnlyByItsOwnAdapterModule() {
        productionFiles.filterNot { it.normalizedPath.contains("/ai/framework-adk/src/main/") }
            .assertNoImportStartingWith("com.google.adk")
        productionFiles.filterNot { it.normalizedPath.contains("/ai/framework-koog/src/main/") }
            .assertNoImportStartingWith("ai.koog")
    }

    /** The adapters change how a turn is driven, never where it is answered: no cloud model class may be used. */
    @Test
    fun noFrameworkAdapterUsesACloudModelOrAnExternalClient() {
        FRAMEWORK_MODULES.flatMap { filesIn(it) }.assertNoImportStartingWith(
            "com.google.adk.kt.models.Gemini", "com.google.adk.kt.firebase", "com.google.genai",
            "ai.koog.prompt.executor.clients.openai", "ai.koog.prompt.executor.clients.anthropic",
            "ai.koog.prompt.executor.clients.google", "ai.koog.prompt.executor.clients.ollama",
            "ai.koog.prompt.executor.ollama", "ai.koog.prompt.executor.llms.all",
        )
    }

    /** Adapters know the runtime and nothing else: not the tools, the engine, the security code or each other. */
    @Test
    fun frameworkAdaptersKnowOnlyTheRuntimeAndTheDomain() {
        filesIn("ai/framework-adk").assertNoImportStartingWith(
            "com.personal.edgeagent.ai.koog", "com.personal.edgeagent.tools", "com.personal.edgeagent.execution",
            "com.personal.edgeagent.core.security", "com.personal.edgeagent.core.database", "android.",
            "com.personal.edgeagent.agents", "com.personal.edgeagent.presentation",
        )
        filesIn("ai/framework-koog").assertNoImportStartingWith(
            "com.personal.edgeagent.ai.adk", "com.personal.edgeagent.tools", "com.personal.edgeagent.execution",
            "com.personal.edgeagent.core.security", "com.personal.edgeagent.core.database", "android.",
            "com.personal.edgeagent.agents", "com.personal.edgeagent.presentation",
        )
    }

    /**
     * The agents are plain Kotlin over the domain, the runtime and the engine. They hold no Android type, no framework,
     * no tool module and none of the security code: the policy that decides an action is out of their reach, so an
     * agent (including the advisory one) cannot change a decision.
     */
    @Test
    fun theAgentsModuleCannotReachTheSecurityDecisionsOrAnyFramework() {
        filesIn("agents").assertNoImportStartingWith(
            "android.", "androidx.", "com.google.adk", "ai.koog", "com.google.ai.edge", "com.google.mlkit",
            "com.personal.edgeagent.tools", "com.personal.edgeagent.core.security",
            "com.personal.edgeagent.core.database", "com.personal.edgeagent.core.platform",
            "com.personal.edgeagent.presentation", "com.personal.edgeagent.ai.litert",
            "com.personal.edgeagent.ai.gemini", "com.personal.edgeagent.ai.adk", "com.personal.edgeagent.ai.koog",
            "com.personal.edgeagent.execution.mock", "java.net", "javax.net", "okhttp3", "io.ktor",
        )
    }

    /** An agent may read an approval's status but never decide one (the resolver stays in the Approval Centre). */
    @Test
    fun noAgentCodeHoldsTheApprovalResolverOrTheToolExecutor() {
        (filesIn("agents") + FRAMEWORK_MODULES.flatMap { filesIn(it) }).assertNoImportStartingWith(
            "com.personal.edgeagent.domain.security.ApprovalResolver", "com.personal.edgeagent.tools.registry",
        )
    }

    /** Each model runtime lives in its own provider module, so swapping or removing one touches one module. */
    @Test
    fun modelRuntimesAreUsedOnlyByTheirOwnProviderModule() {
        val outsideLiteRt = productionFiles.filterNot { it.normalizedPath.contains("/ai/provider-litert/src/main/") }
        val outsideGemini = productionFiles.filterNot { it.normalizedPath.contains("/ai/provider-gemini/src/main/") }
        outsideLiteRt.assertNoImportStartingWith("com.google.ai.edge")
        outsideGemini.assertNoImportStartingWith("com.google.mlkit")
    }

    /** There is no cloud provider and no network code: nothing under :ai may open a connection. */
    @Test
    fun noInferenceModuleTouchesTheNetwork() {
        AI_MODULES.flatMap { filesIn(it) }.assertNoImportStartingWith(
            "java.net", "javax.net", "android.net", "okhttp3", "retrofit2", "io.ktor", "com.google.firebase",
        )
    }

    /** The runtime is plain Kotlin over the domain: it can be tested without a device and knows no adapter. */
    @Test
    fun theInferenceRuntimeKnowsOnlyTheDomain() {
        filesIn("ai/runtime").assertNoImportStartingWith(
            "android.", "androidx.", "com.google.ai.edge", "com.google.mlkit",
            "com.personal.edgeagent.tools", "com.personal.edgeagent.execution",
            "com.personal.edgeagent.core.database", "com.personal.edgeagent.core.platform",
            "com.personal.edgeagent.presentation",
            "com.personal.edgeagent.ai.litert", "com.personal.edgeagent.ai.gemini",
        )
    }

    @Test
    fun providersKnowOnlyTheRuntimeAndNotEachOtherOrTheTools() {
        filesIn("ai/provider-litert").assertNoImportStartingWith(
            "com.personal.edgeagent.ai.gemini", "com.personal.edgeagent.tools", "com.personal.edgeagent.execution",
        )
        filesIn("ai/provider-gemini").assertNoImportStartingWith(
            "com.personal.edgeagent.ai.litert", "com.personal.edgeagent.tools", "com.personal.edgeagent.execution",
        )
    }

    /** The screens reach models only through the domain's ModelManagement, never a provider or the runtime. */
    @Test
    fun screensAndTheEngineDoNotKnowTheInferenceModules() {
        filesIn("presentation").assertNoImportStartingWith(
            "com.personal.edgeagent.ai", "com.google.ai.edge", "com.personal.edgeagent.agents",
        )
        filesIn("execution").assertNoImportStartingWith("com.personal.edgeagent.ai", "com.personal.edgeagent.agents")
    }

    /**
     * Workflows compile to the engine's plans and run on it (docs/WORKFLOW_ENGINE.md section 1). The module therefore
     * knows the domain and the engine only: no tool, no model, no storage, no screen, no scripted agent, and no way to
     * decide an approval.
     */
    @Test
    fun theWorkflowModuleKnowsOnlyTheDomainTheEngineAndTheApprovalRequester() {
        filesIn("workflow").assertNoImportStartingWith(
            "android.", "androidx.", "com.personal.edgeagent.tools", "com.personal.edgeagent.core.database",
            "com.personal.edgeagent.core.datastore", "com.personal.edgeagent.core.platform",
            "com.personal.edgeagent.presentation", "com.personal.edgeagent.agents", "com.personal.edgeagent.ai",
            "com.personal.edgeagent.execution.mock", "com.personal.edgeagent.domain.security.ApprovalResolver",
        )
        filesIn("presentation").assertNoImportStartingWith(
            "com.personal.edgeagent.workflow", "com.personal.edgeagent.execution.memory",
        )
        filesIn("agents").assertNoImportStartingWith("com.personal.edgeagent.workflow")
    }

    /** Nothing becomes a long-term memory without a stated reason, and only the writer can store one. */
    @Test
    fun longTermMemoryIsStoredOnlyThroughTheMemoryWriter() {
        val allowed = listOf(
            "com.personal.edgeagent.domain.memory", // the declaration
            "com.personal.edgeagent.core.database", // the implementation
            "com.personal.edgeagent.core.testing", // the fake
            "com.personal.edgeagent.execution.memory", // the writer, the reader and the manager
            "com.personal.edgeagent.di", // the binding
        )
        productionFiles.filter { "MemoryItemStore" in it.text }.assertTrue { file ->
            allowed.any { file.packagee?.name?.startsWith(it) == true }
        }
        productionFiles.filter { ".insert(" in it.text && "MemoryItem(" in it.text }
            .filterNot { it.normalizedPath.contains("/core/database/") || it.normalizedPath.contains("/core/testing/") }
            .assertTrue { file -> file.normalizedPath.endsWith("/execution/memory/Memory.kt") }
    }

    /** One limiter in the app: nothing builds its own semaphore, so a budget can reach every limit. */
    @Test
    fun thereIsOneLimiterAndItIsThePriorityGate() {
        productionFiles.filter { "kotlinx.coroutines.sync.Semaphore" in it.text }.assertTrue { false }
    }

    /** The monitors and the guard react to events; none of them waits on a timer or loops looking. */
    @Test
    fun noResourceCodeLoopsOrPollsOnATimer() {
        val watchers = productionFiles.filter {
            it.normalizedPath.contains("/resource/") || it.normalizedPath.endsWith("/ModelResourceGuard.kt") ||
                it.normalizedPath.endsWith("/background/Foreground.kt")
        }
        check(watchers.size >= 6) { "Expected the resource classes; found ${watchers.map { it.name }}" }
        val polling = Regex(
            """while\s*\(\s*true\s*\)|\bdelay\(|Thread\.sleep|Timer\(|scheduleAtFixedRate|postDelayed""",
        )
        watchers.assertTrue { !polling.containsMatchIn(it.text) }
    }

    /** The foreground service is started from exactly one place, which follows the work. */
    @Test
    fun theForegroundServiceIsStartedOnlyByItsCoordinator() {
        val starters = productionFiles.filter { "startForegroundService" in it.text }
        check(starters.isNotEmpty()) { "Expected the coordinator to start the service" }
        starters.assertTrue { it.normalizedPath.endsWith("/background/Foreground.kt") }
    }

    /** Every task status is written through the one transition table, so no code can skip a step of a task's life. */
    @Test
    fun everyTaskStatusWriteGoesThroughTheStateMachine() {
        val writers = productionFiles.filter { "tasks.upsert(" in it.text && !it.normalizedPath.contains("/core/") }
        check(writers.size >= 3) { "Expected the recorder and the recovery classes to write tasks; found $writers" }
        writers.assertTrue { "TaskStateMachine" in it.text }
    }
}
