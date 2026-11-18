package com.personal.edgeagent

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.personal.edgeagent.approval.EXTRA_ROUTE
import com.personal.edgeagent.domain.voice.VoiceLaunch
import com.personal.edgeagent.presentation.navigation.AppNavHost
import com.personal.edgeagent.presentation.navigation.Destination
import com.personal.edgeagent.background.ForegroundCoordinator
import com.personal.edgeagent.voice.AppVisibility
import com.personal.edgeagent.voice.VOICE_ACTIONS
import com.personal.edgeagent.presentation.navigation.RouteRequest
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var voiceLaunch: VoiceLaunch

    @Inject
    lateinit var visibility: AppVisibility

    @Inject
    lateinit var foreground: dagger.Lazy<ForegroundCoordinator>

    private var routeRequest by mutableStateOf<RouteRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent {
            EdgeAgentTheme { AppNavHost(routeRequest = routeRequest) }
        }
    }

    override fun onStart() {
        super.onStart()
        visibility.set(true)
        foreground.get().resumeWakeWord()
    }

    override fun onStop() {
        visibility.set(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /**
     * A notification can open a screen; the tile, the headset button and an assistant gesture open the Dashboard and
     * ask it to listen (the app is on screen, which is what lets it use the microphone and audio focus).
     */
    private fun handle(intent: Intent) {
        if (intent.action in VOICE_ACTIONS) {
            routeRequest = RouteRequest(Destination.Dashboard.route)
            voiceLaunch.request()
        } else {
            routeRequest = intent.toRouteRequest()
        }
    }

    private fun Intent.toRouteRequest(): RouteRequest? = getStringExtra(EXTRA_ROUTE)?.let { RouteRequest(it) }
}
