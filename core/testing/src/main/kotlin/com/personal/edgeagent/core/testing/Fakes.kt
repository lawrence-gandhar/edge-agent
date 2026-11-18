package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.CapabilitySnapshot
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.SettingsOpener
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.Duration
import java.time.Instant

/** Single shared set of fakes (docs/TESTING.md section 2). Never re-declare these in feature modules. */

class TestDispatcherProvider(private val dispatcher: CoroutineDispatcher) : DispatcherProvider {
    override val main: CoroutineDispatcher get() = dispatcher
    override val default: CoroutineDispatcher get() = dispatcher
    override val io: CoroutineDispatcher get() = dispatcher
}

class FakeTimeProvider(private var current: Instant = Instant.parse("2026-01-01T00:00:00Z")) : TimeProvider {
    override fun now(): Instant = current
    fun advance(duration: Duration) {
        current = current.plus(duration)
    }
}

class FakeIdGenerator(private val prefix: String = "id") : IdGenerator {
    private var counter = 0
    override fun newId(): String = "$prefix-${++counter}"
}

class FakeStructuredLogger : StructuredLogger {
    val entries = mutableListOf<LogEntry>()
    override suspend fun log(entry: LogEntry) {
        entries += entry
    }
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> get() = state
    override suspend fun update(transform: (AppSettings) -> AppSettings) = state.update(transform)
}

private fun allDenied(): Map<AppPermission, PermissionStatus> =
    AppPermission.entries.associateWith { PermissionStatus.DENIED }

class FakePermissionStatusSource(
    var statuses: Map<AppPermission, PermissionStatus> = allDenied(),
) : PermissionStatusSource {
    override fun read(): Map<AppPermission, PermissionStatus> = statuses
}

class FakePermissionManager(
    initial: Map<AppPermission, PermissionStatus> = allDenied(),
) : PermissionManager {
    private val state = MutableStateFlow(initial)
    var refreshCount = 0
        private set
    var requestableInApp: Set<AppPermission> = setOf(AppPermission.POST_NOTIFICATIONS, AppPermission.RECORD_AUDIO)
    override val statuses: StateFlow<Map<AppPermission, PermissionStatus>> get() = state
    override fun refresh() {
        refreshCount++
    }
    override fun canRequestInApp(permission: AppPermission): Boolean = permission in requestableInApp
    fun set(statuses: Map<AppPermission, PermissionStatus>) {
        state.value = statuses
    }
}

class FakeCapabilityProbe(
    override val capability: Capability,
    var state: CapabilityState = CapabilityState.Available,
    var failure: Throwable? = null,
) : CapabilityProbe {
    override suspend fun probe(): CapabilityState = failure?.let { throw it } ?: state
}

class FakeCapabilityManager(
    initial: Map<Capability, CapabilityState> = emptyMap(),
    private val time: TimeProvider = FakeTimeProvider(),
) : DeviceCapabilityManager {
    private val state = MutableStateFlow(CapabilitySnapshot(initial, time.now()))
    override val snapshot: StateFlow<CapabilitySnapshot> get() = state
    override suspend fun refresh() = state.update { it.copy(takenAt = time.now()) }
}

class FakeBatteryReader(var status: BatteryStatus? = BatteryStatus(percent = 80, charging = false)) : BatteryReader {
    override fun read(): BatteryStatus? = status
}

class FakeSettingsOpener : SettingsOpener {
    val opened = mutableListOf<SettingsTarget>()
    override fun open(target: SettingsTarget): AppResult<Unit> {
        opened += target
        return AppResult.Success(Unit)
    }
}
