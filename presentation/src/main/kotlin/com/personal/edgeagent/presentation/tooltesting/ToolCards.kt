package com.personal.edgeagent.presentation.tooltesting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.presentation.components.SectionCard

/** One card per native tool module, built from the same two controls (field + button). */

@Composable
internal fun AccessibilityCard(onRun: (ToolCommand) -> Unit, onOpenSettings: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    SectionCard(title = "1. Accessibility automation") {
        ToolButton("Read screen") { onRun(ToolCommand.ReadScreen) }
        ToolField("Element text or id", query) { query = it }
        ToolButton("Click element") { onRun(ToolCommand.Click(query)) }
        ToolField("Text to type", text) { text = it }
        ToolButton("Type into element") { onRun(ToolCommand.TypeText(query, text)) }
        ButtonRow(GlobalAction.entries.map { it.name }) { onRun(ToolCommand.Global(it)) }
        ToolButton("Open accessibility settings", primary = false, onClick = onOpenSettings)
    }
}

@Composable
internal fun AppActionsCard(onRun: (ToolCommand) -> Unit) {
    var app by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var hour by rememberSaveable { mutableStateOf("7") }
    var minute by rememberSaveable { mutableStateOf("30") }
    var query by rememberSaveable { mutableStateOf("") }
    SectionCard(title = "2. App actions") {
        ToolField("App name or package", app) { app = it }
        ToolButton("Open app") { onRun(ToolCommand.OpenApp(app)) }
        ToolField("Phone number", phone) { phone = it }
        ToolField("Message", message) { message = it }
        ToolButton("Draft SMS (opens composer, never sends)") { onRun(ToolCommand.DraftSms(phone, message)) }
        ToolField("Alarm hour (0-23)", hour) { hour = it }
        ToolField("Alarm minute (0-59)", minute) { minute = it }
        ToolButton("Set alarm") { onRun(ToolCommand.SetAlarm(hour, minute, "Edge Agent test")) }
        ToolField("Web search query", query) { query = it }
        ToolButton("Search web") { onRun(ToolCommand.WebSearch(query)) }
    }
}

@Composable
internal fun NotificationsCard(onRun: (ToolCommand) -> Unit, onOpenSettings: () -> Unit) {
    var count by rememberSaveable { mutableStateOf("10") }
    var packageFilter by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var reply by rememberSaveable { mutableStateOf("") }
    SectionCard(title = "3. Notifications") {
        ToolField("How many", count) { count = it }
        ToolField("Package filter (optional)", packageFilter) { packageFilter = it }
        ToolButton("Read recent notifications") { onRun(ToolCommand.ReadNotifications(count, packageFilter)) }
        ToolField("Notification key", key) { key = it }
        ToolField("Reply text", reply) { reply = it }
        ToolButton("Reply (asks for approval)") { onRun(ToolCommand.ReplyNotification(key, reply)) }
        ToolButton("Dismiss notification") { onRun(ToolCommand.DismissNotification(key)) }
        ToolButton("Open notification access settings", primary = false, onClick = onOpenSettings)
    }
}

@Composable
internal fun SystemCard(onRun: (ToolCommand) -> Unit) {
    var stream by rememberSaveable { mutableStateOf("MUSIC") }
    var percent by rememberSaveable { mutableStateOf("50") }
    SectionCard(title = "4. System control") {
        ToolButton("Device status") { onRun(ToolCommand.DeviceStatus) }
        ToolField("Volume stream (MUSIC, RING, ALARM, NOTIFICATION, SYSTEM)", stream) { stream = it }
        ToolField("Volume percent", percent) { percent = it }
        ToolButton("Set volume") { onRun(ToolCommand.SetVolume(stream, percent)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton("Flashlight on") { onRun(ToolCommand.Flashlight(true)) }
            ToolButton("Flashlight off", primary = false) { onRun(ToolCommand.Flashlight(false)) }
        }
        ButtonRow(listOf("WIFI", "BLUETOOTH", "ACCESSIBILITY", "NOTIFICATION_ACCESS", "APP_SETTINGS"), "Panel: ") {
            onRun(ToolCommand.OpenPanel(it))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonRow(names: List<String>, prefix: String = "", onClick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name -> ToolButton(prefix + name, primary = false) { onClick(name) } }
    }
}

@Composable
private fun ToolField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}

@Composable
private fun ToolButton(text: String, primary: Boolean = true, onClick: () -> Unit) {
    if (primary) Button(onClick = onClick) { Text(text) } else OutlinedButton(onClick = onClick) { Text(text) }
}
