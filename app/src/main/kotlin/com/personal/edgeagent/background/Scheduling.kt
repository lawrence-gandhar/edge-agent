package com.personal.edgeagent.background

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.personal.edgeagent.domain.resource.BackgroundScheduling
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

const val RETENTION_WORK = "retention"
const val RECOVERY_WORK = "recovery"
fun workflowWorkName(workflowId: String) = "workflow-$workflowId"
private const val BACKOFF_MINUTES = 5L
private const val MIN_REPEAT_MILLIS = 15 * 60 * 1_000L

/** Requests to the system's work scheduler. The workers themselves decide, when they run, whether to go ahead. */
class WorkManagerScheduling(private val context: Context) : BackgroundScheduling {
    private val notLow = Constraints.Builder().setRequiresBatteryNotLow(true).build()

    private val work get() = WorkManager.getInstance(context)

    override fun scheduleRetention() {
        val request = PeriodicWorkRequestBuilder<RetentionWorker>(1, TimeUnit.DAYS).setConstraints(notLow).build()
        work.enqueueUniquePeriodicWork(RETENTION_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun scheduleWorkflow(workflowId: String, delayMillis: Long, repeatMillis: Long?) {
        val data = workDataOf(KEY_WORKFLOW_ID to workflowId)
        val name = workflowWorkName(workflowId)
        if (repeatMillis == null) {
            val request = OneTimeWorkRequestBuilder<ScheduledWorkflowWorker>()
                .setInputData(data).setConstraints(notLow).setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES).build()
            work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
        } else {
            val every = repeatMillis.coerceAtLeast(MIN_REPEAT_MILLIS)
            val request = PeriodicWorkRequestBuilder<ScheduledWorkflowWorker>(every, TimeUnit.MILLISECONDS)
                .setInputData(data).setConstraints(notLow).setInitialDelay(delayMillis, TimeUnit.MILLISECONDS).build()
            work.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }

    override fun cancelWorkflow(workflowId: String) {
        work.cancelUniqueWork(workflowWorkName(workflowId))
    }

    override fun recoverSoon() {
        val request = OneTimeWorkRequestBuilder<RecoveryWorker>().build()
        work.enqueueUniqueWork(RECOVERY_WORK, ExistingWorkPolicy.KEEP, request)
    }
}

/** How the receivers and workers reach the app's graph; none of them is created by Hilt itself. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackgroundEntryPoint {
    fun scheduling(): BackgroundScheduling
    fun workerDependencies(): WorkerDependencies
}

/**
 * Wakes the app after the phone restarts, but only while the person has the setting on: the receiver is switched
 * off in the manifest and [BootRecoverySwitch] turns it on and off with the setting, so with it off the system never
 * starts the app at boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val graph = EntryPointAccessors.fromApplication(context.applicationContext, BackgroundEntryPoint::class.java)
        graph.scheduling().recoverSoon()
    }
}

/** Turns the boot receiver on or off. Only the component state changes; nothing is killed. */
class BootRecoverySwitch(private val context: Context) {
    private val receiver = ComponentName(context, BootReceiver::class.java)

    fun apply(enabled: Boolean) {
        val state = when {
            enabled -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(receiver, state, PackageManager.DONT_KILL_APP)
    }

    fun isEnabled(): Boolean =
        context.packageManager.getComponentEnabledSetting(receiver) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
}
