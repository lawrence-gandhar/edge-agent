package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.ActivityLauncher
import com.personal.edgeagent.domain.tools.ContactLookup
import com.personal.edgeagent.domain.tools.ContactNumber
import com.personal.edgeagent.domain.tools.BrightnessControl
import com.personal.edgeagent.domain.tools.CapturedNotification
import com.personal.edgeagent.domain.tools.DeviceStatus
import com.personal.edgeagent.domain.tools.DeviceStatusSource
import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.domain.tools.LaunchRequest
import com.personal.edgeagent.domain.tools.LaunchableApp
import com.personal.edgeagent.domain.tools.LaunchableApps
import com.personal.edgeagent.domain.tools.NotificationActions
import com.personal.edgeagent.domain.tools.NotificationSource
import com.personal.edgeagent.domain.tools.TorchControl
import com.personal.edgeagent.domain.tools.UiBounds
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot
import com.personal.edgeagent.domain.tools.VolumeControl
import com.personal.edgeagent.domain.tools.VolumeRange
import com.personal.edgeagent.domain.tools.VolumeStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private const val NODE_WIDTH = 100
private const val NODE_ROW_HEIGHT = 100
private const val NODE_HEIGHT = 50
private const val DEFAULT_STREAM_MAX = 15
private const val DEFAULT_BATTERY_PERCENT = 76
private const val DEFAULT_VOLUME_PERCENT = 50

/** Fakes and builders for the native tool modules (docs/TESTING.md section 2). */

fun aNode(
    index: Int = 0,
    text: String? = null,
    id: String? = null,
    desc: String? = null,
    className: String? = "android.widget.TextView",
    clickable: Boolean = false,
    editable: Boolean = false,
    enabled: Boolean = true,
    scrollable: Boolean = false,
    password: Boolean = false,
) = UiNode(
    index = index,
    path = listOf(index),
    className = className,
    resourceId = id,
    text = text,
    contentDescription = desc,
    bounds = UiBounds(0, index * NODE_ROW_HEIGHT, NODE_WIDTH, index * NODE_ROW_HEIGHT + NODE_HEIGHT),
    clickable = clickable,
    editable = editable,
    focused = false,
    enabled = enabled,
    scrollable = scrollable,
    password = password,
)

fun aSnapshot(vararg nodes: UiNode, pkg: String = "com.example.app", truncated: Boolean = false) =
    UiSnapshot(pkg, nodes.toList(), truncated)

class FakeAccessibilityGateway(
    var snapshot: AppResult<UiSnapshot> = AppResult.Success(aSnapshot()),
) : AccessibilityGateway {
    val clicked = mutableListOf<UiNode>()
    val typed = mutableListOf<Pair<UiNode, String>>()
    val performed = mutableListOf<GlobalAction>()
    var actionResult: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun snapshot(): AppResult<UiSnapshot> = snapshot
    override suspend fun click(node: UiNode): AppResult<Unit> = actionResult.also { clicked += node }
    override suspend fun setText(node: UiNode, text: String): AppResult<Unit> =
        actionResult.also { typed += node to text }
    override suspend fun perform(action: GlobalAction): AppResult<Unit> = actionResult.also { performed += action }
}

fun aNotification(
    key: String = "key-1",
    pkg: String = "com.chat",
    title: String? = "Alice",
    text: String? = "Hi there",
    postedAt: Long = 1_000,
    canReply: Boolean = true,
) = CapturedNotification(
    key = key,
    packageName = pkg,
    appName = "Chat",
    title = title,
    text = text,
    postedAtMillis = postedAt,
    category = "msg",
    actions = if (canReply) listOf("Reply") else emptyList(),
    canReply = canReply,
)

class FakeNotificationSource(initial: List<CapturedNotification> = emptyList()) : NotificationSource {
    private val state = MutableStateFlow(initial)
    override val notifications: StateFlow<List<CapturedNotification>> get() = state
    fun set(list: List<CapturedNotification>) {
        state.value = list
    }
}

class FakeNotificationActions : NotificationActions {
    val replies = mutableListOf<Pair<String, String>>()
    val dismissed = mutableListOf<String>()
    var result: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun reply(key: String, text: String): AppResult<Unit> = result.also { replies += key to text }
    override suspend fun dismiss(key: String): AppResult<Unit> = result.also { dismissed += key }
}

class FakeActivityLauncher : ActivityLauncher {
    val requests = mutableListOf<LaunchRequest>()
    var result: AppResult<Unit> = AppResult.Success(Unit)
    override fun launch(request: LaunchRequest): AppResult<Unit> = result.also { requests += request }
}

class FakeLaunchableApps(var apps: List<LaunchableApp> = emptyList()) : LaunchableApps {
    override fun list(): List<LaunchableApp> = apps
}

class FakeVolumeControl(
    private val ranges: Map<VolumeStream, VolumeRange> =
        VolumeStream.entries.associateWith { VolumeRange(0, DEFAULT_STREAM_MAX) },
) : VolumeControl {
    val indices = mutableMapOf<VolumeStream, Int>()
    var failure: AppError? = null

    override fun range(stream: VolumeStream): VolumeRange = ranges.getValue(stream)
    override fun current(stream: VolumeStream): Int = indices[stream] ?: range(stream).min
    override fun set(stream: VolumeStream, index: Int): AppResult<Unit> {
        failure?.let { return failure(it) }
        indices[stream] = index
        return AppResult.Success(Unit)
    }
}

class FakeTorchControl(var result: AppResult<Unit> = AppResult.Success(Unit)) : TorchControl {
    val calls = mutableListOf<Boolean>()
    override fun set(enabled: Boolean): AppResult<Unit> = result.also { calls += enabled }
}

class FakeBrightnessControl(var result: AppResult<Unit> = AppResult.Success(Unit)) : BrightnessControl {
    val calls = mutableListOf<Int>()
    override fun set(percent: Int): AppResult<Unit> = result.also { calls += percent }
}

class FakeDeviceStatusSource(
    var status: DeviceStatus = DeviceStatus(
        battery = BatteryStatus(percent = DEFAULT_BATTERY_PERCENT, charging = true, health = "GOOD"),
        ringerMode = "NORMAL",
        volumePercent = VolumeStream.entries.associateWith { DEFAULT_VOLUME_PERCENT },
        network = "WIFI",
        wifiEnabled = true,
        deviceModel = "Test Phone",
        androidVersion = "15 (API 35)",
    ),
) : DeviceStatusSource {
    override fun read(): DeviceStatus = status
}

/** Facade-level fakes for presentation tests: they record each call as a readable string. */

class FakeAccessibilityAutomation : com.personal.edgeagent.domain.tools.AccessibilityAutomation {
    val calls = mutableListOf<String>()
    var textResult: AppResult<String> = AppResult.Success("{\"pkg\":\"x\"}")
    var unitResult: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun readScreen(): AppResult<String> = textResult.also { calls += "readScreen" }
    override suspend fun click(
        query: String,
        approved: Boolean,
        first: Boolean,
        avoid: String?,
        wholeWord: Boolean,
    ): AppResult<Unit> =
        unitResult.also {
            calls += "click:$query:$approved" + (if (first) ":first" else "") + (avoid?.let { ":avoid=$it" } ?: "")
        }
    override suspend fun typeText(query: String, text: String): AppResult<Unit> =
        unitResult.also { calls += "type:$query:$text" }
    override suspend fun globalAction(name: String): AppResult<Unit> = unitResult.also { calls += "global:$name" }
}

class FakeAppActions : com.personal.edgeagent.domain.tools.AppActions {
    val calls = mutableListOf<String>()
    var unitResult: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun launchApp(packageNameOrName: String): AppResult<String> {
        calls += "open:$packageNameOrName"
        return unitResult.let { if (it is AppResult.Failure) it else AppResult.Success("com.pkg") }
    }
    override suspend fun draftMessage(recipient: String, message: String): AppResult<Unit> =
        unitResult.also { calls += "sms:$recipient:$message" }
    override suspend fun createAlarm(hour: Int, minute: Int, label: String): AppResult<Unit> =
        unitResult.also { calls += "alarm:$hour:$minute:$label" }
    override suspend fun openCamera(): AppResult<Unit> = unitResult.also { calls += "camera" }
    override suspend fun search(query: String, approved: Boolean): AppResult<Unit> =
        unitResult.also { calls += "search:$query:$approved" }
    override suspend fun searchYoutube(query: String, approved: Boolean): AppResult<Unit> =
        unitResult.also { calls += "youtube:$query:$approved" }
}

class FakeNotificationTools : com.personal.edgeagent.domain.tools.NotificationTools {
    val calls = mutableListOf<String>()
    var textResult: AppResult<String> = AppResult.Success("[]")
    var unitResult: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun listRecent(count: Int, packageFilter: String?): AppResult<String> =
        textResult.also { calls += "list:$count:$packageFilter" }
    override suspend fun reply(key: String, replyText: String, approved: Boolean): AppResult<Unit> =
        unitResult.also { calls += "reply:$key:$replyText:$approved" }
    override suspend fun dismiss(key: String): AppResult<Unit> = unitResult.also { calls += "dismiss:$key" }
}

class FakeSystemControl : com.personal.edgeagent.domain.tools.SystemControl {
    val calls = mutableListOf<String>()
    var unitResult: AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun deviceStatus(): AppResult<String> =
        AppResult.Success("{\"deviceModel\":\"x\"}").also { calls += "status" }
    override suspend fun changeVolume(streamType: String, levelPercent: Int): AppResult<Unit> =
        unitResult.also { calls += "volume:$streamType:$levelPercent" }
    override suspend fun setTorch(enable: Boolean): AppResult<Unit> = unitResult.also { calls += "torch:$enable" }
    override suspend fun setBrightness(levelPercent: Int): AppResult<Unit> =
        unitResult.also { calls += "brightness:$levelPercent" }
    override suspend fun openSettings(panelType: String): AppResult<Unit> =
        unitResult.also { calls += "panel:$panelType" }
}

class FakeContactLookup(
    var result: AppResult<List<ContactNumber>> = AppResult.Success(emptyList()),
) : ContactLookup {
    val asked = mutableListOf<String>()
    override fun find(name: String): AppResult<List<ContactNumber>> = result.also { asked += name }
}
