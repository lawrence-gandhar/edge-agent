package com.personal.edgeagent

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.personal.edgeagent.appupdate.EXTRA_CHECK_UPDATE
import com.personal.edgeagent.appupdate.UpdateAnnouncer
import com.personal.edgeagent.approval.EXTRA_ROUTE
import kotlinx.coroutines.launch
import com.personal.edgeagent.domain.voice.VoiceLaunch
import com.personal.edgeagent.presentation.navigation.AppNavHost
import com.personal.edgeagent.presentation.navigation.Destination
import com.personal.edgeagent.background.ForegroundCoordinator
import com.personal.edgeagent.voice.AppVisibility
import com.personal.edgeagent.voice.VOICE_ACTIONS
import com.personal.edgeagent.presentation.navigation.RouteRequest
import com.personal.edgeagent.presentation.settings.UpdatePromptRoute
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
    lateinit var updates: dagger.Lazy<UpdateAnnouncer>

    @Inject
    lateinit var foreground: dagger.Lazy<ForegroundCoordinator>

    private var routeRequest by mutableStateOf<RouteRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handle(intent)
            checkForUpdate(intent)
        }
        setContent {
            EdgeAgentTheme {
                AppNavHost(routeRequest = routeRequest)
                UpdatePromptRoute()
            }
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
        checkForUpdate(intent)
    }

    /** Asks about a new version when the app opens (always after a tap on the notification; otherwise only if on). */
    private fun checkForUpdate(intent: Intent) {
        lifecycleScope.launch { updates.get().runOnOpen(intent.getBooleanExtra(EXTRA_CHECK_UPDATE, false)) }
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
