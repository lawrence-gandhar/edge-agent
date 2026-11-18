package com.personal.edgeagent.tools

import android.content.Intent
import android.os.Build
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.personal.edgeagent.background.ACTION_STOP_AGENTS
import com.personal.edgeagent.background.AgentForegroundService
import com.personal.edgeagent.background.AgentWorkerFactory
import com.personal.edgeagent.background.KEY_WORKFLOW_ID
import com.personal.edgeagent.background.RECOVERY_WORK
import com.personal.edgeagent.background.RETENTION_WORK
import com.personal.edgeagent.background.RecoveryWorker
import com.personal.edgeagent.background.RetentionWorker
import com.personal.edgeagent.background.ScheduledWorkflowWorker
import com.personal.edgeagent.background.workflowWorkName
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import com.personal.edgeagent.execution.resource.PlanPriority
import com.personal.edgeagent.workflow.DEMO_STEP_AGENT_ID
import com.personal.edgeagent.workflow.demoParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val THERMAL_SEVERE = 3
private const val RUN_TIMEOUT_MILLIS = 60_000L
private const val SHORT_WAIT_MILLIS = 1_500L

/**
 * Phase 9 on the real Hilt graph and the real operating system. The conditions are not faked: heat comes from
 * `cmd thermalservice`, the battery from `dumpsys battery`, memory pressure from `am send-trim-memory`, and the
 * app's own monitor hears them as it would hear the real thing. Everything is put back after each test.
 */
class BackgroundDeviceTest {
    private val entry = tools()
    private val manager = entry.workflowManager()
    private val created = mutableListOf<String>()

    private fun budget() = entry.resourceBudgets().budget.value

    private fun newId() = "bg-" + UUID.randomUUID().toString().take(8)

    private fun save(vararg steps: WorkflowStep): WorkflowDefinition {
        val definition = WorkflowDefinition(newId(), "Background test", "device test", 1, steps.toList())
        created += definition.id
        return (runBlocking { manager.save(definition) } as AppResult.Success).value
    }

    private fun step(id: String, delay: Long) = WorkflowStep(id, DEMO_STEP_AGENT_ID, emptySet(), demoParams(id, delay, false))

    private fun awaitRun(runId: String, timeout: Long = RUN_TIMEOUT_MILLIS): WorkflowRun {
        eventually("run $runId to finish", timeout) { runBlocking { entry.workflowRunStore().find(runId) }?.status?.isFinished == true }
        return runBlocking { entry.workflowRunStore().find(runId) }!!
    }

    private fun serviceDump() = DeviceShell.run("dumpsys activity services $APP_ID")

    private fun serviceIsForeground() = serviceDump().let { "AgentForegroundService" in it && "isForeground=true" in it }

    @Before
    fun startClean() {
        // Without this Android keeps the service running but does not show its notification.
        DeviceShell.run("pm grant $APP_ID android.permission.POST_NOTIFICATIONS")
        resetPhone()
        eventually("a normal budget") { budget().maxConcurrentAgents == 4 && budget().allowBackgroundWork }
    }

    @After
    fun putEverythingBack() {
        resetPhone()
        runBlocking { created.forEach { manager.delete(it) } }
        runBlocking { entry.agentScheduler().cancelAll() }
        WorkManager.getInstance(targetContext()).cancelAllWork()
    }

    private fun resetPhone() {
        DeviceShell.run("dumpsys battery reset")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) DeviceShell.run("cmd thermalservice reset")
    }

    private fun lowBattery() {
        DeviceShell.run("dumpsys battery unplug")
        DeviceShell.run("dumpsys battery set level 10")
    }

    // ---- budgets follow the real phone

    @Test
    fun aHotPhoneLowersTheBudgetAndACoolPhoneRestoresIt() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        DeviceShell.run("cmd thermalservice override-status $THERMAL_SEVERE")
        eventually("the budget to follow the heat") { budget().unloadModel }
        val hot = budget()
        assertEquals(1, hot.maxConcurrentAgents)
        assertEquals(0, hot.maxConcurrentInference)
        assertFalse(hot.allowModelLoad)
        assertFalse(hot.allowBackgroundWork)
        assertNotNull(hot.reason)

        DeviceShell.run("cmd thermalservice reset")
        eventually("the budget to recover") { budget().maxConcurrentAgents == 4 }
        assertEquals(1, budget().maxConcurrentInference)
        assertTrue(budget().allowModelLoad)
    }

    @Test
    fun aLowBatteryPutsOffScheduledWorkButNotWhatThePersonAsksFor() {
        lowBattery()
        eventually("scheduled work to wait") { !budget().allowBackgroundWork }
        assertEquals("a person's request is not slowed by a low battery", 4, budget().maxConcurrentAgents)
        assertTrue(budget().allowModelLoad)

        DeviceShell.run("dumpsys battery reset")
        eventually("scheduled work to go again") { budget().allowBackgroundWork }
    }

    @Test
    fun aMemoryWarningGivesTheModelBackUntilTheSystemSaysItIsFine() {
        DeviceShell.run("am send-trim-memory $APP_ID RUNNING_LOW")
        eventually("the budget to follow the memory warning") { entry.resourceMonitor().snapshot.value.lowMemory }
        assertTrue(budget().unloadModel)
        assertFalse(budget().allowModelLoad)
        assertEquals("agents are left alone", 4, budget().maxConcurrentAgents)

        DeviceShell.run("dumpsys battery set level 80") // any event makes the monitor read the system again
        eventually("the memory warning to clear") { !entry.resourceMonitor().snapshot.value.lowMemory }
        assertTrue(budget().allowModelLoad)
    }

    @Test
    fun theDashboardNumbersComeFromTheRealPhone() {
        DeviceShell.run("dumpsys battery set level 42")
        eventually("the battery reading") { entry.resourceMonitor().snapshot.value.batteryPercent == 42 }
        assertNotNull(entry.resourceMonitor().snapshot.value.availableMemoryMegabytes)
        assertEquals(entry.resourceMonitor().snapshot.value.batteryPercent, 42)
    }

    @Test
    fun scheduledPlansWaitWhileThePhoneCannotAffordThemAndInteractiveOnesDoNot() = runBlocking {
        lowBattery()
        eventually("scheduled work to wait") { !budget().allowBackgroundWork }
        val scheduler = entry.agentScheduler()
        val background = CompletableDeferred<Unit>()
        val waiting = async { scheduler.run(PlanPriority.BACKGROUND) { background.complete(Unit) } }
        assertNull("held back", withTimeoutOrNull(SHORT_WAIT_MILLIS) { background.await() })
        assertEquals("a plan that only waits is not active work", 0, scheduler.count.value)
        assertEquals("fine", scheduler.run(PlanPriority.INTERACTIVE) { "fine" })

        DeviceShell.run("dumpsys battery reset")
        assertNotNull(withTimeoutOrNull(RUN_TIMEOUT_MILLIS) { waiting.await() })
        assertTrue(background.isCompleted)
    }

    // ---- the foreground service follows the work

    @Test
    fun theServiceRunsOnlyWhilePlansRunWithItsNotificationAndStopsWhenTheyEnd() {
        val runId = (runBlocking { manager.start(save(step("a", 6_000)).id) } as AppResult.Success).value
        eventually("the foreground service") { serviceIsForeground() }
        val dump = serviceDump()
        assertTrue("typed special use, as the manifest declares", "0x40000000" in dump || Build.VERSION.SDK_INT < 34)
        val notifications = DeviceShell.run("dumpsys notification --noredact")
        assertTrue("the notification names the work", "Agents are working" in notifications)
        assertTrue("and offers Stop", "Stop" in notifications)
        assertEquals(0, entry.foregroundCoordinator().refusals)

        awaitRun(runId)
        eventually("the service to stop with the work", 15_000) { !serviceIsForeground() && "AgentForegroundService" !in serviceDump() }
    }

    @Test
    fun theStopActionCancelsEveryPlanRecordsItAndLeavesNothingRunning() {
        val runId = (runBlocking { manager.start(save(step("slow", 40_000)).id) } as AppResult.Success).value
        eventually("the plan to be running") { entry.agentScheduler().count.value == 1 && serviceIsForeground() }

        targetContext().startService(Intent(targetContext(), AgentForegroundService::class.java).setAction(ACTION_STOP_AGENTS))

        val run = awaitRun(runId, 20_000)
        assertEquals(WorkflowRunStatus.CANCELLED, run.status)
        val steps = runBlocking { manager.steps(runId) }.associate { it.stepId to it.status }
        assertEquals(TaskStatus.CANCELLED, steps["slow"])
        eventually("no plan left", 10_000) { entry.agentScheduler().count.value == 0 }
        eventually("the service to end", 15_000) { "AgentForegroundService" !in serviceDump() }
        assertNull("the model was given back", entry.modelManager().loaded.value)
    }

    // ---- workers run without the screen

    private inline fun <reified W : ListenableWorker> worker(input: Map<String, Any> = emptyMap()): W =
        TestListenableWorkerBuilder<W>(targetContext())
            .setWorkerFactory(AgentWorkerFactory { entry.workerDependencies() })
            .setInputData(workDataOf(*input.toList().toTypedArray()))
            .build()

    @Test
    fun theRecoveryAndRetentionWorkersRunAndSucceedWithNothingToDo() = runBlocking {
        assertEquals(ListenableWorker.Result.success(), (worker<RetentionWorker>() as RetentionWorker).doWork())
        val result = (worker<RecoveryWorker>() as RecoveryWorker).doWork()
        assertTrue(result is ListenableWorker.Result.Success)
    }

    @Test
    fun theScheduledWorkflowWorkerRunsAStoredWorkflowAsBackgroundWork() = runBlocking {
        val definition = save(step("only", 300))
        val result = (worker<ScheduledWorkflowWorker>(mapOf(KEY_WORKFLOW_ID to definition.id)) as ScheduledWorkflowWorker).doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        val runs = entry.workflowRunStore().observe(20).first().filter { it.workflowId == definition.id }
        assertEquals(WorkflowRunStatus.SUCCEEDED, runs.single().status)
    }

    @Test
    fun theScheduledWorkflowWorkerStepsAsideWhenThePhoneCannotAffordItAndStartsNothing() = runBlocking {
        val definition = save(step("only", 300))
        lowBattery()
        eventually("scheduled work to wait") { !budget().allowBackgroundWork }

        val result = (worker<ScheduledWorkflowWorker>(mapOf(KEY_WORKFLOW_ID to definition.id)) as ScheduledWorkflowWorker).doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        assertTrue(entry.workflowRunStore().observe(20).first().none { it.workflowId == definition.id })
    }

    @Test
    fun aWorkerWithoutAWorkflowFailsInsteadOfGuessing() = runBlocking {
        assertEquals(ListenableWorker.Result.failure(), (worker<ScheduledWorkflowWorker>() as ScheduledWorkflowWorker).doWork())
    }

    // ---- requests to the system's scheduler

    private fun infos(name: String): List<WorkInfo> = WorkManager.getInstance(targetContext()).getWorkInfosForUniqueWork(name).get()

    @Test
    fun requestsAreUniqueByNameAndCanBeCancelled() {
        val scheduling = entry.backgroundScheduling()
        scheduling.scheduleRetention()
        scheduling.scheduleRetention()
        assertEquals("asking twice makes one", 1, infos(RETENTION_WORK).size)

        scheduling.scheduleWorkflow("wf-x", delayMillis = 3_600_000)
        assertEquals(WorkInfo.State.ENQUEUED, infos(workflowWorkName("wf-x")).single().state)
        scheduling.cancelWorkflow("wf-x")
        assertEquals(WorkInfo.State.CANCELLED, infos(workflowWorkName("wf-x")).single().state)

        scheduling.recoverSoon()
        assertEquals(1, infos(RECOVERY_WORK).size)
    }

    // ---- the restart wake-up is the person's choice

    @Test
    fun theBootReceiverIsOffUntilTheSettingTurnsItOn() {
        val switch = entry.bootRecoverySwitch()
        runBlocking { entry.settingsRepository().update { it.copy(recoverOnBoot = false) } }
        eventually("the receiver to follow the setting") { !switch.isEnabled() }

        runBlocking { entry.settingsRepository().update { it.copy(recoverOnBoot = true) } }
        eventually("the receiver to follow the setting") { switch.isEnabled() }

        runBlocking { entry.settingsRepository().update { it.copy(recoverOnBoot = false) } }
        eventually("the receiver to switch off again") { !switch.isEnabled() }
    }
}
