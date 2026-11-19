package com.personal.edgeagent.domain.update

import com.personal.edgeagent.domain.inference.addressWarning
import com.personal.edgeagent.domain.inference.hostOf
import kotlinx.coroutines.flow.StateFlow

/** One published release, as the person's own server describes it in `version.json` (ADR-051). */
data class UpdateOffer(
    val versionCode: Long,
    val versionName: String,
    /** The APK's file name or path, relative to the update address. */
    val apk: String,
    val sizeBytes: Long,
    /** Lower-case hex SHA-256 of the APK. */
    val sha256: String,
    val notes: String = "",
)

/** The saved choices for updates. Nothing is requested until [isConsented] and an address are both there. */
data class UpdateSettings(
    val url: String = "",
    /** The host the person agreed to contact; changing the address makes it stale, so the agreement is asked again. */
    val consentedTo: String = "",
    /** Off by default: the once-a-day background check and the notification. */
    val checkDaily: Boolean = false,
    /** "Skip this version": that release is not announced again, a newer one is. */
    val skippedVersionCode: Long = 0,
    /** The newest release a notification was already posted for, so one release gives one notification. */
    val notifiedVersionCode: Long = 0,
    val recentAddresses: List<String> = emptyList(),
) {
    val host: String get() = hostOf(url)
    val isConsented: Boolean get() = consentedTo.isNotEmpty() && consentedTo == host

    /** An address that may be used at all: http only to a private network, https anywhere. */
    val addressProblem: String? get() = addressWarning(url)

    /** Whether the background check may notify about [offer]: new to this phone, not skipped, not announced before. */
    fun shouldAnnounce(offer: UpdateOffer): Boolean =
        offer.versionCode > skippedVersionCode && offer.versionCode > notifiedVersionCode
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val offer: UpdateOffer) : UpdateState
    data class Downloading(val offer: UpdateOffer, val percent: Int) : UpdateState
    data class Installing(val offer: UpdateOffer) : UpdateState

    /** Android must first be told this app may install apps ("Install unknown apps"). */
    data class NeedsInstallPermission(val offer: UpdateOffer) : UpdateState

    /** The check failed (offline, bad address, bad file). Shown on the Settings card, never as a pop-up. */
    data class CheckFailed(val reason: String) : UpdateState

    /** The update failed after the person said yes; the old version is untouched. */
    data class InstallFailed(val offer: UpdateOffer, val reason: String) : UpdateState
}

/**
 * Looks for a newer release on the person's own server and installs it over the running app, keeping every setting
 * (same package and signing key: Android replaces the code and leaves the data).
 */
interface AppUpdater {
    val state: StateFlow<UpdateState>

    /** The version this phone runs, for example "1.0.7". */
    val installedVersionName: String

    /** Asks the saved address for the newest release. Makes no request without an address and the person's consent. */
    suspend fun check(): UpdateState

    /** Downloads, verifies and installs [offer]. Android then shows its own confirmation. */
    suspend fun install(offer: UpdateOffer)

    /** Back to [UpdateState.Idle] ("Not now"). */
    fun dismiss()
}
