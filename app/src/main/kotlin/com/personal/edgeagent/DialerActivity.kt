package com.personal.edgeagent

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.edgeagent.presentation.dialer.DialerRoute
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * The phone app's screen (ADR-056): the dial pad for `ACTION_DIAL` and `tel:` links, and the call screen that the
 * incoming-call notification opens over the lock screen. A number from outside only fills the pad.
 */
@AndroidEntryPoint
class DialerActivity : ComponentActivity() {
    private var number by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        showOverLockScreen()
        number = numberFrom(intent)
        setContent { EdgeAgentTheme { DialerRoute(initialNumber = number, onClose = ::finish) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        number = numberFrom(intent)
    }

    private fun numberFrom(intent: Intent): String? = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }
}
