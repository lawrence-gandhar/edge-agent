package com.personal.edgeagent.presentation.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.presentation.components.SectionCard

const val SPEAK_REPLIES_LABEL = "Read answers aloud"
const val RUN_SPOKEN_LABEL = "Run spoken requests without asking"
const val VOICE_CARD_TITLE = "Voice"
private const val SPEED_STEPS = 7

internal fun speedText(percent: Int) = "Speaking speed: $percent%"

/** The three voice choices. Spoken requests are shown for the person to run unless they turn the second one on. */
@Composable
internal fun VoiceSettingsCard(
    settings: AppSettings,
    onSpeakReplies: (Boolean) -> Unit,
    onRunSpoken: (Boolean) -> Unit,
    onSpeed: (Int) -> Unit,
) {
    SectionCard(title = VOICE_CARD_TITLE) {
        Text(
            "On this phone (the default), sound is turned into text and back without leaving it. If you switch " +
                "to My server on the Dashboard, the sound is sent to your server while you speak. " +
                "A spoken request waits in the text box for you to run it. Anything that needs approval still " +
                "waits for you in the app, never by voice.",
        )
        SwitchRow(SPEAK_REPLIES_LABEL, settings.speakReplies, onSpeakReplies)
        SwitchRow(RUN_SPOKEN_LABEL, settings.runSpokenRequests, onRunSpoken)
        Text(speedText(settings.speechSpeedPercent))
        Slider(
            value = settings.speechSpeedPercent.toFloat(),
            onValueChange = { onSpeed(it.toInt()) },
            valueRange = AppSettings.SPEED_RANGE.first.toFloat()..AppSettings.SPEED_RANGE.last.toFloat(),
            steps = SPEED_STEPS,
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
