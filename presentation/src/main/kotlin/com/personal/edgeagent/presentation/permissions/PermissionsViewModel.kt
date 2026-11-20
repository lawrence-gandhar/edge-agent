package com.personal.edgeagent.presentation.permissions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.SettingsOpener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class PermissionRowUi(
    val permission: AppPermission,
    val title: String,
    val description: String,
    val granted: Boolean,
    val canRequestInApp: Boolean,
)

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class PermissionsViewModel @Inject constructor(
    private val manager: PermissionManager,
    private val settingsOpener: SettingsOpener,
) : ViewModel() {
    val rows: StateFlow<List<PermissionRowUi>> = manager.statuses
        .map { statuses -> toRows(statuses, manager::canRequestInApp) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = toRows(manager.statuses.value, manager::canRequestInApp),
        )

    fun refresh() = manager.refresh()

    fun openSettings(permission: AppPermission) {
        settingsOpener.open(permission.settingsTarget)
    }
}

/** Pure mapping from OS state to UI rows (unit-tested). */
fun toRows(
    statuses: Map<AppPermission, PermissionStatus>,
    canRequestInApp: (AppPermission) -> Boolean,
): List<PermissionRowUi> = AppPermission.entries.map { permission ->
    val granted = statuses[permission] == PermissionStatus.GRANTED
    PermissionRowUi(
        permission = permission,
        title = permission.title(),
        description = permission.description(),
        granted = granted,
        canRequestInApp = !granted && canRequestInApp(permission),
    )
}

private fun AppPermission.title(): String = when (this) {
    AppPermission.POST_NOTIFICATIONS -> "Notifications"
    AppPermission.ACCESSIBILITY -> "Accessibility service"
    AppPermission.NOTIFICATION_ACCESS -> "Notification access"
    AppPermission.RECORD_AUDIO -> "Microphone"
    AppPermission.READ_CONTACTS -> "Contacts"
    AppPermission.CALL_PHONE -> "Phone calls"
}

private fun AppPermission.description(): String = when (this) {
    AppPermission.POST_NOTIFICATIONS -> "Shows approval requests and background task status."
    AppPermission.ACCESSIBILITY -> "Lets agents read and operate other apps' screens. You enable it in Settings."
    AppPermission.NOTIFICATION_ACCESS -> "Lets agents read and summarise notifications. You enable it in Settings."
    AppPermission.RECORD_AUDIO -> "Lets you speak a request. It becomes text on this phone and is never saved or sent."
    AppPermission.READ_CONTACTS ->
        "Lets the message agent find a contact's number by name. Only the matching name and number are read."
    AppPermission.CALL_PHONE ->
        "Lets this phone app place a call you start or approve. Calls never start by themselves."
}
