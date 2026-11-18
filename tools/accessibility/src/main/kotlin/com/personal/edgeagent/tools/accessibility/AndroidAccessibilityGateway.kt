package com.personal.edgeagent.tools.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The real gateway over a connected [AccessibilityService]. Calls are serialised and run off the main thread. */
internal class AndroidAccessibilityGateway(
    private val service: AccessibilityService,
    private val dispatchers: DispatcherProvider,
    private val reader: AccessibilityTreeReader = AccessibilityTreeReader(),
    private val performer: NodeActionPerformer = NodeActionPerformer(),
) : AccessibilityGateway {
    private val lock = Mutex()

    override suspend fun snapshot(): AppResult<UiSnapshot> = withRoot { AppResult.Success(reader.read(it)) }

    override suspend fun click(node: UiNode): AppResult<Unit> = withRoot { performer.click(it, node) }

    override suspend fun setText(node: UiNode, text: String): AppResult<Unit> =
        withRoot { performer.setText(it, node, text) }

    override suspend fun perform(action: GlobalAction): AppResult<Unit> = when (action) {
        GlobalAction.SCROLL_FORWARD -> withRoot { performer.scroll(it, forward = true) }
        GlobalAction.SCROLL_BACKWARD -> withRoot { performer.scroll(it, forward = false) }
        else -> lock.withLock { withContext(dispatchers.default) { global(action) } }
    }

    private fun global(action: GlobalAction): AppResult<Unit> {
        val code = when (action) {
            GlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            GlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            else -> AccessibilityService.GLOBAL_ACTION_RECENTS
        }
        return outcome(service.performGlobalAction(code), action.name.lowercase())
    }

    private suspend fun <T> withRoot(block: (AccessibilityNodeInfo) -> AppResult<T>): AppResult<T> =
        lock.withLock {
            withContext(dispatchers.default) {
                val root = service.rootInActiveWindow
                    ?: return@withContext failure(AppError.Unavailable("No readable window (empty or secure screen)"))
                root.use(block)
            }
        }
}
