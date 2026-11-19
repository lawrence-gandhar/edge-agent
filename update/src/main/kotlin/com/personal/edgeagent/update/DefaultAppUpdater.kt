package com.personal.edgeagent.update

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.update.AppUpdater
import com.personal.edgeagent.domain.update.UpdateOffer
import com.personal.edgeagent.domain.update.UpdateSettings
import com.personal.edgeagent.domain.update.UpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

private const val MANIFEST = "version.json"

/**
 * Checks the person's own server for a newer release and installs it over the running app (ADR-051). Every decision
 * here is plain code: nothing is requested without an address, an agreement and an acceptable address; a download is
 * installed only if its size, checksum, package name and signing key all match.
 */
class DefaultAppUpdater(
    private val settings: SettingsRepository,
    private val http: UpdateHttp,
    private val installed: InstalledVersion,
    private val cacheDir: File,
    private val inspector: ArchiveInspector,
    private val installer: ApkInstaller,
    scope: CoroutineScope,
    results: Flow<String> = InstallResultBus.failures,
) : AppUpdater {
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = mutableState
    override val installedVersionName: String = installed.name

    init {
        scope.launch { results.collect(::installEnded) }
    }

    override suspend fun check(): UpdateState {
        mutableState.value = UpdateState.Checking
        return lookup().also { mutableState.value = it }
    }

    override suspend fun install(offer: UpdateOffer) {
        val config = settings.settings.first().update
        val refusal = usable(config)
        when {
            refusal != null -> fail(offer, refusal)
            !installer.canInstall() -> mutableState.value = UpdateState.NeedsInstallPermission(offer)
            else -> fetchAndInstall(config, offer)
        }
    }

    override fun dismiss() {
        mutableState.value = UpdateState.Idle
    }

    private suspend fun lookup(): UpdateState {
        val config = settings.settings.first().update
        usable(config)?.let { return UpdateState.CheckFailed(it) }
        return http.text(base(config) + MANIFEST).andThen(VersionManifest::parse).fold(
            onSuccess = { if (it.versionCode > installed.code) UpdateState.Available(it) else UpdateState.UpToDate },
            onFailure = { UpdateState.CheckFailed(it.message) },
        )
    }

    private suspend fun fetchAndInstall(config: UpdateSettings, offer: UpdateOffer) {
        val file = File(cacheDir, "update-${offer.versionCode}.apk")
        try {
            val problem = download(config, offer, file) ?: ApkChecks.problem(file, offer)
                ?: inspector.problem(file, installed.code)
            if (problem != null) return fail(offer, problem)
            mutableState.value = UpdateState.Installing(offer)
            val handed = installer.install(file)
            if (handed is AppResult.Failure) fail(offer, handed.error.message)
        } finally {
            file.delete()
        }
    }

    private suspend fun download(config: UpdateSettings, offer: UpdateOffer, file: File): String? {
        mutableState.value = UpdateState.Downloading(offer, 0)
        val result = http.download(base(config) + offer.apk, file, offer.sizeBytes) {
            mutableState.value = UpdateState.Downloading(offer, it)
        }
        return (result as? AppResult.Failure)?.error?.message
    }

    private fun installEnded(reason: String) {
        val offer = (mutableState.value as? UpdateState.Installing)?.offer ?: return
        fail(offer, reason)
    }

    private fun fail(offer: UpdateOffer, reason: String) {
        mutableState.value = UpdateState.InstallFailed(offer, reason)
    }

    /** Why nothing may be requested right now, or null. */
    private fun usable(config: UpdateSettings): String? = when {
        config.addressProblem != null -> config.addressProblem
        !config.isConsented -> "Agree to contact ${config.host} before checking for updates"
        else -> null
    }

    private fun base(config: UpdateSettings) = config.url.trim().trimEnd('/') + "/"
}
