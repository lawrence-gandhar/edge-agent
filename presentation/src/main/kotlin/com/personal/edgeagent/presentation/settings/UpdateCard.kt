package com.personal.edgeagent.presentation.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.update.UpdateOffer
import com.personal.edgeagent.domain.update.UpdateSettings
import com.personal.edgeagent.domain.update.UpdateState
import com.personal.edgeagent.presentation.components.SectionCard

const val UPDATE_CARD_TITLE = "App updates (optional)"
const val CHECK_NOW_LABEL = "Check now"
const val UPDATE_NOW_LABEL = "Update now"
const val DAILY_CHECK_LABEL = "Look for a new version every day (on Wi-Fi) and notify me"

@Composable
fun UpdateCardRoute(viewModel: UpdateViewModel = hiltViewModel()) {
    UpdateCard(
        saved = viewModel.settings.collectAsStateWithLifecycle().value,
        state = viewModel.state.collectAsStateWithLifecycle().value,
        installedVersion = viewModel.installedVersion,
        onSave = viewModel::saveAddress,
        onAgree = viewModel::agree,
        onDaily = viewModel::setDaily,
        onCheck = viewModel::checkNow,
    )
}

/**
 * Where new versions come from. Nothing is requested until an address is saved and its host agreed to; the look-up
 * only reads a small file and never sends anything about the person or the phone.
 */
@Composable
fun UpdateCard(
    saved: UpdateSettings,
    state: UpdateState,
    installedVersion: String,
    onSave: (String) -> Unit,
    onAgree: () -> Unit,
    onDaily: (Boolean) -> Unit,
    onCheck: () -> Unit,
) {
    SectionCard(title = UPDATE_CARD_TITLE) {
        Text("Installed version: $installedVersion")
        Text(
            "Updates come from your own server. A new version replaces this one and keeps all your settings; " +
                "Android asks you to confirm.",
        )
        AddressEditor(saved, onSave)
        Consent(saved, onAgree)
        DailySwitch(saved, onDaily)
        Button(onClick = onCheck, enabled = saved.isConsented && state != UpdateState.Checking) {
            Text(CHECK_NOW_LABEL)
        }
        Text(statusText(state, installedVersion))
    }
}

@Composable
private fun AddressEditor(saved: UpdateSettings, onSave: (String) -> Unit) {
    var address by remember(saved.url) { mutableStateOf(saved.url) }
    val problem = UpdateSettings(url = address).addressProblem.takeIf { address.isNotBlank() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text("Update address") },
            singleLine = true,
            isError = problem != null,
            supportingText = problem?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        RecentAddresses(saved.recentAddresses) { address = it }
        OutlinedButton(onClick = { onSave(address) }, enabled = address.trim() != saved.url) {
            Text("Save address")
        }
    }
}

@Composable
private fun Consent(saved: UpdateSettings, onAgree: () -> Unit) {
    if (saved.url.isBlank() || saved.addressProblem != null || saved.isConsented) return
    Text("Allow Edge Agent to contact ${saved.host} to look for new versions?")
    OutlinedButton(onClick = onAgree) { Text("Agree") }
}

@Composable
private fun DailySwitch(saved: UpdateSettings, onDaily: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.toggleable(
            value = saved.checkDaily, enabled = saved.isConsented, role = Role.Switch, onValueChange = onDaily,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(DAILY_CHECK_LABEL, modifier = Modifier.weight(1f))
        Switch(checked = saved.checkDaily, onCheckedChange = null, enabled = saved.isConsented)
    }
}

internal fun statusText(state: UpdateState, installed: String): String = when (state) {
    UpdateState.Idle -> ""
    UpdateState.Checking -> "Checking..."
    UpdateState.UpToDate -> "You have the newest version ($installed)."
    is UpdateState.Available -> "Version ${state.offer.versionName} is available."
    is UpdateState.Downloading -> "Downloading version ${state.offer.versionName}: ${state.percent}%"
    is UpdateState.Installing -> "Waiting for Android to confirm the install of ${state.offer.versionName}."
    is UpdateState.NeedsInstallPermission -> "Android must first allow Edge Agent to install updates."
    is UpdateState.CheckFailed -> "Could not check: ${state.reason}"
    is UpdateState.InstallFailed -> "The update did not install: ${state.reason}"
}

/** The question "Version X is available. Update?" and everything after a Yes. Shown over any screen. */
@Composable
fun UpdatePromptRoute(viewModel: UpdateViewModel = hiltViewModel()) {
    val context = LocalContext.current
    UpdatePrompt(
        state = viewModel.state.collectAsStateWithLifecycle().value,
        onUpdate = viewModel::install,
        onNotNow = viewModel::dismiss,
        onSkip = viewModel::skip,
        onAllowInstalls = {
            val uri = Uri.parse("package:${context.packageName}")
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
        },
    )
}

@Composable
fun UpdatePrompt(
    state: UpdateState,
    onUpdate: (UpdateOffer) -> Unit,
    onNotNow: () -> Unit,
    onSkip: (UpdateOffer) -> Unit,
    onAllowInstalls: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> PromptDialog(
            title = "Version ${state.offer.versionName} is available",
            text = state.offer.notes.ifBlank { "Update now? Your settings are kept." },
            confirm = UPDATE_NOW_LABEL to { onUpdate(state.offer) },
            dismiss = "Not now" to onNotNow,
            extra = "Skip this version" to { onSkip(state.offer) },
        )
        is UpdateState.Downloading -> PromptDialog(
            "Downloading ${state.offer.versionName}", "${state.percent}%", "Hide" to onNotNow,
        )
        is UpdateState.Installing -> PromptDialog(
            "Installing ${state.offer.versionName}", "Confirm the install on the Android screen.", "Close" to onNotNow,
        )
        is UpdateState.NeedsInstallPermission -> PromptDialog(
            title = "Allow updates",
            text = "Android needs your OK once to let Edge Agent install updates. " +
                "Turn on \"Allow from this source\", come back, and tap Update now again.",
            confirm = "Open settings" to onAllowInstalls,
            dismiss = "Not now" to onNotNow,
        )
        is UpdateState.InstallFailed -> PromptDialog("The update did not install", state.reason, "OK" to onNotNow)
        else -> Unit
    }
}

@Composable
private fun PromptDialog(
    title: String,
    text: String,
    confirm: Pair<String, () -> Unit>,
    dismiss: Pair<String, () -> Unit>? = null,
    extra: Pair<String, () -> Unit>? = null,
) {
    AlertDialog(
        onDismissRequest = { (dismiss ?: confirm).second() },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = confirm.second) { Text(confirm.first) } },
        dismissButton = {
            Row {
                extra?.let { TextButton(onClick = it.second) { Text(it.first) } }
                dismiss?.let { TextButton(onClick = it.second) { Text(it.first) } }
            }
        },
    )
}
