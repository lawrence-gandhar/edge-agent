package com.personal.edgeagent

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.personal.edgeagent.presentation.dialer.DialerRoute
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import com.personal.edgeagent.tools.telecom.AndroidDialerRole
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The phone app's screen (ADR-056): the dial pad for `ACTION_DIAL` and `tel:` links, and the call screen that the
 * incoming-call notification opens over the lock screen. A number from outside only fills the pad.
 */
@AndroidEntryPoint
class DialerActivity : ComponentActivity() {
    @Inject
    lateinit var role: AndroidDialerRole

    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    private var number by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        role.starter = roleRequest::launch
        enableEdgeToEdge()
        showOverLockScreen()
        number = numberFrom(intent)
        setContent {
            EdgeAgentTheme {
                Surface(Modifier.fillMaxSize()) { DialerRoute(initialNumber = number, onClose = ::finish) }
            }
        }
    }

    override fun onDestroy() {
        role.starter = null
        super.onDestroy()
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
