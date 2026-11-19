package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.core.common.AppResult

/** What the app wants the OS to open. Android Intents are built from these in :tools:appactions. */
sealed interface LaunchRequest {
    data class OpenApp(val packageName: String) : LaunchRequest

    /** Opens the messaging composer pre-filled. Nothing is ever sent by us. */
    data class ComposeMessage(val phoneNumber: String, val body: String) : LaunchRequest
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : LaunchRequest
    data class WebSearch(val query: String) : LaunchRequest

    /** Opens the YouTube app on the results for [query]. */
    data class YoutubeSearch(val query: String) : LaunchRequest

    /** Opens the camera ready for a still photo. The camera app saves the photo when the person taps the shutter. */
    data object OpenCamera : LaunchRequest
}

/** One phone number of one contact, as the contacts list gives it. */
data class ContactNumber(val name: String, val number: String)

/** Finds contacts by name. Reads only the name and number of the contacts that match; nothing is kept. */
fun interface ContactLookup {
    /** Fails with a permission error until the person has allowed Contacts. */
    fun find(name: String): AppResult<List<ContactNumber>>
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
    /** [recipient] is a phone number or the name of a contact. */
    suspend fun draftMessage(recipient: String, message: String): AppResult<Unit>
    suspend fun createAlarm(hour: Int, minute: Int, label: String): AppResult<Unit>
    suspend fun openCamera(): AppResult<Unit>

    /** Subject to the user's [com.personal.edgeagent.domain.NetworkPolicy]; [approved] answers "ask each time". */
    suspend fun search(query: String, approved: Boolean = false): AppResult<Unit>

    /** Same network policy as [search]: opens YouTube on the results for [query]. */
    suspend fun searchYoutube(query: String, approved: Boolean = false): AppResult<Unit>
}
