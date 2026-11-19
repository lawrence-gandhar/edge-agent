package com.personal.edgeagent.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

@Composable
fun SettingsRoute(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings = viewModel.settings.collectAsStateWithLifecycle().value
    SettingsScreen(
        settings = settings,
        onBack = onBack,
        onNetworkPolicy = viewModel::setNetworkPolicy,
        onRecoverOnBoot = viewModel::setRecoverOnBoot,
        onSpeakReplies = viewModel::setSpeakReplies,
        onRunSpoken = viewModel::setRunSpokenRequests,
        onSpeed = viewModel::setSpeechSpeed,
        wakeStatus = viewModel.wakeStatus.collectAsStateWithLifecycle().value,
        onWakeOn = viewModel::turnWakeWordOn,
        onWakeOff = viewModel::turnWakeWordOff,
        onWakeHours = viewModel::setWakeHours,
        remoteCard = { RemoteInferenceCardRoute() },
        updateCard = { UpdateCardRoute() },
    )
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onNetworkPolicy: (NetworkPolicy) -> Unit,
    onRecoverOnBoot: (Boolean) -> Unit = {},
    onSpeakReplies: (Boolean) -> Unit = {},
    onRunSpoken: (Boolean) -> Unit = {},
    onSpeed: (Int) -> Unit = {},
    wakeStatus: WakeWordStatus = WakeWordStatus.Off,
    onWakeOn: () -> Unit = {},
    onWakeOff: () -> Unit = {},
    onWakeHours: (Int, Int) -> Unit = { _, _ -> },
    remoteCard: @Composable () -> Unit = {},
    updateCard: @Composable () -> Unit = {},
) {
    ScreenScaffold(title = "Settings", onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { remoteCard() }
            item { updateCard() }
            item { NetworkPolicyCard(settings.networkPolicy, onNetworkPolicy) }
            item { LimitsCard(settings) }
            item { VoiceSettingsCard(settings, onSpeakReplies, onRunSpoken, onSpeed) }
            item { WakeWordCard(settings, wakeStatus, onWakeOn, onWakeOff, onWakeHours) }
            item { BootRecoveryCard(settings.recoverOnBoot, onRecoverOnBoot) }
        }
    }
}

@Composable
private fun NetworkPolicyCard(selected: NetworkPolicy, onSelect: (NetworkPolicy) -> Unit) {
    SectionCard(title = "Web search policy") {
        Text("Controls whether agents may hand a search query to your browser. Nothing else leaves the device.")
        NetworkPolicy.entries.forEach { policy ->
            Row(
                modifier = Modifier.selectable(
                    selected = policy == selected,
                    role = Role.RadioButton,
                ) { onSelect(policy) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = policy == selected, onClick = null)
                Text(text = policyLabel(policy), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

internal fun policyLabel(policy: NetworkPolicy): String = when (policy) {
    NetworkPolicy.DISABLED -> "Disabled"
    NetworkPolicy.ASK_EACH_TIME -> "Ask each time"
    NetworkPolicy.ALLOWED -> "Allowed"
}

const val BOOT_RECOVERY_LABEL = "Check for interrupted work after the phone restarts"

@Composable
private fun BootRecoveryCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    SectionCard(title = "After a restart") {
        Text(
            "When the phone starts, the app wakes briefly to check whether a workflow was cut off, and finishes " +
                "what is safe to repeat. Anything that may already have happened is left for you to review. " +
                "Off by default.",
        )
        Row(
            modifier = Modifier.toggleable(value = enabled, role = Role.Switch, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(BOOT_RECOVERY_LABEL, modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = null)
        }
    }
}

@Composable
private fun LimitsCard(settings: AppSettings) {
    SectionCard(title = "Execution limits") {
        Text("Concurrent agents: ${settings.maxConcurrentAgents}")
        Text("Concurrent inference requests: ${settings.maxConcurrentInference}")
        Text("Execution history kept: ${settings.executionRetentionDays} days")
    }
}
