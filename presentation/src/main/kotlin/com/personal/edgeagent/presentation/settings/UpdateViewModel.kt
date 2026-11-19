package com.personal.edgeagent.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.inference.withRecent
import com.personal.edgeagent.domain.update.AppUpdater
import com.personal.edgeagent.domain.update.UpdateOffer
import com.personal.edgeagent.domain.update.UpdateSettings
import com.personal.edgeagent.domain.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val updater: AppUpdater,
) : ViewModel() {
    val settings: StateFlow<UpdateSettings> = repository.settings.map { it.update }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = UpdateSettings(),
    )
    val state: StateFlow<UpdateState> = updater.state
    val installedVersion: String get() = updater.installedVersionName

    /** Saves the address (trimmed, and kept in the list of recent ones). A new host needs the agreement again. */
    fun saveAddress(url: String) =
        change { it.copy(url = url.trim(), recentAddresses = it.recentAddresses.withRecent(url)) }

    /** Records the person's agreement to contact the host of the saved address. */
    fun agree() = change { it.copy(consentedTo = it.host) }

    fun setDaily(on: Boolean) = change { it.copy(checkDaily = on) }

    fun checkNow() {
        viewModelScope.launch { updater.check() }
    }

    fun install(offer: UpdateOffer) {
        viewModelScope.launch { updater.install(offer) }
    }

    fun dismiss() = updater.dismiss()

    /** "Skip this version": this release is not announced again, a newer one is. */
    fun skip(offer: UpdateOffer) {
        change { it.copy(skippedVersionCode = offer.versionCode) }
        updater.dismiss()
    }

    private fun change(transform: (UpdateSettings) -> UpdateSettings) {
        viewModelScope.launch { repository.update { it.copy(update = transform(it.update)) } }
    }
}
