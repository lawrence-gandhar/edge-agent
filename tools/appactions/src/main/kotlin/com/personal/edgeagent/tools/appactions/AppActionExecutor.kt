package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.isSuccess
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.tools.ActivityLauncher
import com.personal.edgeagent.domain.tools.AppActions
import com.personal.edgeagent.domain.tools.ContactLookup
import com.personal.edgeagent.domain.tools.LaunchRequest
import com.personal.edgeagent.domain.tools.LaunchableApps
import kotlinx.coroutines.flow.first

/**
 * Module 2: opens apps and prepares standard Intents. It never sends anything itself: SMS only opens the composer
 * with the text filled in, alarms open the clock app, and web search is gated by the user's network policy.
 * Rich results come from [AppActions]; the four spec signatures below are thin wrappers.
 */
class AppActionExecutor(
    private val apps: LaunchableApps,
    private val launcher: ActivityLauncher,
    private val settings: SettingsRepository,
    private val contacts: ContactLookup,
    private val resolver: AppResolver = AppResolver(),
) : AppActions {
    override suspend fun launchApp(packageNameOrName: String): AppResult<String> =
        resolver.resolve(packageNameOrName, apps.list()).andThen { app ->
            launcher.launch(LaunchRequest.OpenApp(app.packageName)).map { app.packageName }
        }

    override suspend fun draftMessage(recipient: String, message: String): AppResult<Unit> =
        validate(ActionInputValidator.message(message))
            ?: numberFor(contacts, recipient).andThen { launcher.launch(LaunchRequest.ComposeMessage(it, message)) }

    override suspend fun createAlarm(hour: Int, minute: Int, label: String): AppResult<Unit> =
        validate(ActionInputValidator.alarm(hour, minute, label))
            ?: launcher.launch(LaunchRequest.SetAlarm(hour, minute, label))

    override suspend fun openCamera(): AppResult<Unit> = launcher.launch(LaunchRequest.OpenCamera)

    override suspend fun search(query: String, approved: Boolean): AppResult<Unit> =
        validate(ActionInputValidator.searchQuery(query)) ?: gatedBySearchPolicy(approved) {
            launcher.launch(LaunchRequest.WebSearch(query.trim()))
        }

    // Opens another app on the song; this app makes no network request, so the web search policy does not apply.
    override suspend fun searchYoutube(query: String, approved: Boolean): AppResult<Unit> =
        validate(ActionInputValidator.searchQuery(query)) ?: launcher.launch(LaunchRequest.YoutubeSearch(query.trim()))

    // --- Spec signatures (Boolean) ---

    suspend fun openApp(packageNameOrName: String): Boolean = launchApp(packageNameOrName).isSuccess

    suspend fun draftSmsOrMessage(recipient: String, message: String): Boolean =
        draftMessage(recipient, message).isSuccess

    suspend fun setAlarm(hour: Int, minute: Int, label: String): Boolean = createAlarm(hour, minute, label).isSuccess

    suspend fun searchWeb(query: String): Boolean = search(query, approved = false).isSuccess

    private suspend fun gatedBySearchPolicy(approved: Boolean, launch: () -> AppResult<Unit>): AppResult<Unit> =
        when (settings.settings.first().networkPolicy) {
            NetworkPolicy.DISABLED -> failure(AppError.Blocked("Web search is disabled in Settings"))
            NetworkPolicy.ASK_EACH_TIME ->
                if (approved) launch() else failure(AppError.ApprovalRequired("Web search needs your approval"))
            NetworkPolicy.ALLOWED -> launch()
        }
}

/** First validation error as a failure, or null when every argument is valid. */
private fun validate(vararg errors: AppError?): AppResult.Failure? =
    errors.firstNotNullOfOrNull { it }?.let { failure(it) }

/** A phone number is used as it is; anything else is a contact name, looked up in the contacts list. */
internal fun numberFor(contacts: ContactLookup, recipient: String): AppResult<String> =
    if (ActionInputValidator.phoneNumber(recipient) == null) {
        AppResult.Success(recipient.trim())
    } else {
        contacts.find(recipient.trim()).andThen { ContactPicker.pick(recipient, it) }
    }
