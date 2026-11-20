package com.personal.edgeagent.presentation.dialer

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallState

private val KEY_ROWS = listOf("123", "456", "789", "*0#")
private val GAP = Arrangement.spacedBy(8.dp)

/** The phone app: the dial pad, or the call screen while a call exists. [initialNumber] only fills the pad. */
@Composable
fun DialerRoute(initialNumber: String?, onClose: () -> Unit, viewModel: DialerViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    LaunchedEffect(initialNumber) { initialNumber?.let(viewModel::prefill) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ui.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("dialer-message"))
        }
        if (ui.calls.isEmpty()) {
            RoleCard(ui, onRequest = viewModel::requestRole)
            Pad(ui, viewModel, onGrant = { permission.launch(Manifest.permission.CALL_PHONE) })
            TextButton(onClick = onClose) { Text("Back") }
        } else {
            ui.calls.forEach { CallPanel(it, ui.scripts, viewModel.commands) }
        }
    }
}

@Composable
private fun RoleCard(ui: DialerUi, onRequest: () -> Unit) {
    if (ui.roleHeld || !ui.roleAvailable) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = GAP) {
            Text("Make this your phone app so it can ring and show calls.")
            Button(onClick = onRequest, modifier = Modifier.testTag("make-default")) {
                Text("Make this my phone app")
            }
        }
    }
}

@Composable
private fun Pad(ui: DialerUi, viewModel: DialerViewModel, onGrant: () -> Unit) {
    Text(
        ui.digits.ifEmpty { "Enter a number" },
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.testTag("dial-digits"),
    )
    KEY_ROWS.forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            row.forEach { key -> Key(key, onClick = { viewModel.press(key) }) }
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = viewModel::backspace, modifier = Modifier.testTag("key-backspace")) {
            Text("Delete")
        }
        if (ui.canCall) {
            Button(
                onClick = viewModel::call,
                enabled = ui.digits.isNotBlank(),
                modifier = Modifier.testTag("call-button"),
            ) { Text("Call") }
        } else {
            Button(onClick = onGrant, modifier = Modifier.testTag("allow-calls")) { Text("Allow calls") }
        }
    }
}

@Composable
private fun Key(key: Char, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.testTag("key-$key")) { Text(key.toString()) }
}

@Composable
private fun CallPanel(call: CallInfo, scripts: List<CallScript>, commands: CallCommands) {
    Card(Modifier.fillMaxWidth().testTag("call-${call.id}")) {
        Column(Modifier.padding(12.dp), verticalArrangement = GAP) {
            Text(call.number.ifBlank { "Unknown number" }, style = MaterialTheme.typography.titleLarge)
            Text(call.state.label(), modifier = Modifier.testTag("call-state"))
            if (call.state == CallState.RINGING) {
                RingingActions(call, scripts, commands)
            } else {
                ActiveActions(call, commands)
            }
        }
    }
}

@Composable
private fun RingingActions(call: CallInfo, scripts: List<CallScript>, commands: CallCommands) {
    Row(horizontalArrangement = GAP) {
        Button(onClick = { commands.answer(call.id) }, modifier = Modifier.testTag("answer")) { Text("Answer") }
        OutlinedButton(onClick = { commands.decline(call.id) }, modifier = Modifier.testTag("decline")) {
            Text("Decline")
        }
    }
    scripts.forEach { script ->
        OutlinedButton(
            onClick = { commands.answerWithScript(call.id, script) },
            modifier = Modifier.testTag("assistant-${script.name}"),
        ) { Text("Assistant answers: ${script.name}") }
    }
}

@Composable
private fun ActiveActions(call: CallInfo, commands: CallCommands) {
    Row(horizontalArrangement = GAP) {
        Toggle("mute", if (call.muted) "Unmute" else "Mute") { commands.mute(!call.muted) }
        Toggle("speaker", if (call.speaker) "Earpiece" else "Speaker") { commands.speaker(!call.speaker) }
        val onHold = call.state == CallState.HOLDING
        Toggle("hold", if (onHold) "Resume" else "Hold") { commands.hold(call.id, !onHold) }
    }
    Button(onClick = { commands.hangUp(call.id) }, modifier = Modifier.testTag("hang-up")) { Text("Hang up") }
}

@Composable
private fun Toggle(tag: String, label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(label) }
}

private fun CallState.label(): String = when (this) {
    CallState.RINGING -> "Incoming call"
    CallState.DIALING -> "Calling"
    CallState.ACTIVE -> "In call"
    CallState.HOLDING -> "On hold"
    CallState.DISCONNECTED -> "Ended"
}
