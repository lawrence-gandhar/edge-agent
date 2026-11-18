package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.core.common.AppResult

/** What the app wants the OS to open. Android Intents are built from these in :tools:appactions. */
sealed interface LaunchRequest {
    data class OpenApp(val packageName: String) : LaunchRequest

    /** Opens the messaging composer pre-filled. Nothing is ever sent by us. */
    data class ComposeMessage(val phoneNumber: String, val body: String) : LaunchRequest
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : LaunchRequest
    data class WebSearch(val query: String) : LaunchRequest
}

fun interface ActivityLauncher {
    fun launch(request: LaunchRequest): AppResult<Unit>
}

data class LaunchableApp(val label: String, val packageName: String)

/** Installed apps with a launcher entry (subject to Android package-visibility rules). */
fun interface LaunchableApps {
    fun list(): List<LaunchableApp>
}

interface AppActions {
    /** Returns the package that was launched. */
    suspend fun launchApp(packageNameOrName: String): AppResult<String>
    suspend fun draftMessage(phoneNumber: String, message: String): AppResult<Unit>
    suspend fun createAlarm(hour: Int, minute: Int, label: String): AppResult<Unit>

    /** Subject to the user's [com.personal.edgeagent.domain.NetworkPolicy]; [approved] answers "ask each time". */
    suspend fun search(query: String, approved: Boolean = false): AppResult<Unit>
}
