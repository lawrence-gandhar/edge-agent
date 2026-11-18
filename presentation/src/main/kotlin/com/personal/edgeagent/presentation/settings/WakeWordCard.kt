package com.personal.edgeagent.presentation.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.domain.voice.describe
import com.personal.edgeagent.presentation.components.SectionCard

const val WAKE_CARD_TITLE = "Wake word (optional)"
const val WAKE_SWITCH_LABEL = "Listen for the wake phrase"
const val WAKE_AGREE_LABEL = "I agree, turn it on"
const val WAKE_CANCEL_LABEL = "Not now"
const val WAKE_CONSENT_TITLE = "Turn on the wake word?"
private const val HOURS_STEPS = 23

/** What the person must know before the phone listens all the time. Shown in full before anything is switched on. */
const val WAKE_CONSENT_TEXT =
    "The phone will listen for the phrase \"Hey computer\" in the background, using the microphone, until you turn " +
        "this off. Listening happens only on this phone: sound is checked for the phrase and thrown away at once. " +
        "Nothing is recorded, saved or sent, and nothing heard before the phrase is kept. A notification stays " +
        "visible the whole time and has a Turn off button. It uses some battery. It pauses by itself when battery " +
        "saver is on, the battery is low, the phone is hot or short of memory, outside the hours you choose, and " +
        "while you speak to the app. When the phrase is heard the app opens for you to speak; if the app is away " +
        "you tap a notification. It never approves anything: approvals stay in the app."

private const val STARTING_TEXT = "Starting. Open the app with the microphone allowed."

internal fun hoursText(from: Int, to: Int): String {
    val allDay = from == to || (from == 0 && to == AppSettings.HOURS_PER_DAY)
    return if (allDay) "Active hours: all day" else "Active hours: $from:00 to $to:00"
}

/** Whether the wake word is on, with its consent screen, its live status and its active hours. Off by default. */
@Composable
internal fun WakeWordCard(
    settings: AppSettings,
    status: WakeWordStatus,
    onTurnOn: () -> Unit,
    onTurnOff: () -> Unit,
    onHours: (Int, Int) -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val on = settings.wakeWordEnabled && settings.wakeWordConsented
    SectionCard(title = WAKE_CARD_TITLE) {
        Text("Off unless you turn it on. Push to talk and the tile never need it.")
        Row(
            modifier = Modifier.toggleable(
                value = on,
                role = Role.Switch,
                onValueChange = { if (it) asking = true else onTurnOff() },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(WAKE_SWITCH_LABEL, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Switch(checked = on, onCheckedChange = null)
        }
        if (on) WakeDetails(settings, status, onHours)
    }
    if (asking) WakeConsentDialog(onAgree = { asking = false; onTurnOn() }, onCancel = { asking = false })
}

@Composable
private fun WakeConsentDialog(onAgree: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(WAKE_CONSENT_TITLE) },
        text = { Text(WAKE_CONSENT_TEXT) },
        confirmButton = { TextButton(onClick = onAgree) { Text(WAKE_AGREE_LABEL) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(WAKE_CANCEL_LABEL) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WakeDetails(settings: AppSettings, status: WakeWordStatus, onHours: (Int, Int) -> Unit) {
    Text(if (status == WakeWordStatus.Off) STARTING_TEXT else status.describe())
    Text(hoursText(settings.wakeWordFromHour, settings.wakeWordToHour))
    RangeSlider(
        value = settings.wakeWordFromHour.toFloat()..settings.wakeWordToHour.toFloat(),
        onValueChange = { onHours(it.start.toInt(), it.endInclusive.toInt()) },
        valueRange = 0f..AppSettings.HOURS_PER_DAY.toFloat(),
        steps = HOURS_STEPS,
    )
}
