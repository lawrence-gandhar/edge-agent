package com.personal.edgeagent.tools.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Android entry point only: it publishes a gateway to [ConnectedService] while the system has it bound.
 * The user must enable it manually in Settings; nothing here grants itself access.
 */
@AndroidEntryPoint
class AccessibilityAutomationService : AccessibilityService() {
    @Inject
    lateinit var connection: ConnectedService<AccessibilityGateway>

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private var gateway: AccessibilityGateway? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        gateway = AndroidAccessibilityGateway(this, dispatchers).also(connection::connect)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    // The tools pull screen state on demand, so events are not used.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private fun release() {
        gateway?.let(connection::disconnect)
        gateway = null
    }
}
