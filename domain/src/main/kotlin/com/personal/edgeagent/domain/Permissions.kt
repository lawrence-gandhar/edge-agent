package com.personal.edgeagent.domain

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow

/** Permissions and special accesses shown on the Permissions screen. */
enum class AppPermission(val settingsTarget: SettingsTarget, val isRuntimePermission: Boolean) {
    POST_NOTIFICATIONS(SettingsTarget.APP_NOTIFICATIONS, isRuntimePermission = true),
    ACCESSIBILITY(SettingsTarget.ACCESSIBILITY, isRuntimePermission = false),
    NOTIFICATION_ACCESS(SettingsTarget.NOTIFICATION_ACCESS, isRuntimePermission = false),
    RECORD_AUDIO(SettingsTarget.APP_DETAILS, isRuntimePermission = true),
    READ_CONTACTS(SettingsTarget.APP_DETAILS, isRuntimePermission = true),
    CALL_PHONE(SettingsTarget.APP_DETAILS, isRuntimePermission = true),
}

enum class PermissionStatus { GRANTED, DENIED }

/** Reads the current OS state of every [AppPermission]. */
fun interface PermissionStatusSource {
    fun read(): Map<AppPermission, PermissionStatus>
}

/** Opens the system Settings screen where the user can grant [target]. Never grants anything itself. */
fun interface SettingsOpener {
    fun open(target: SettingsTarget): AppResult<Unit>
}

/** Holds permission state for the UI. Refreshed on resume rather than polled. */
interface PermissionManager {
    val statuses: StateFlow<Map<AppPermission, PermissionStatus>>
    fun refresh()

    /** True when the OS can show an in-app dialog for [permission]; otherwise the user must use Settings. */
    fun canRequestInApp(permission: AppPermission): Boolean
}
