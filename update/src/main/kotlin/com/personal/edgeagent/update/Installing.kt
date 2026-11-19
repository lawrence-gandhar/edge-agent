package com.personal.edgeagent.update

import com.personal.edgeagent.core.common.AppResult
import java.io.File

/** Looks inside a downloaded APK before Android is asked to install it. */
fun interface ArchiveInspector {
    /** Why [file] must not replace the running app (other app, other signing key, not newer), or null when it may. */
    fun problem(file: File, installedVersionCode: Long): String?
}

/** Hands a verified APK to Android's installer. */
interface ApkInstaller {
    /** Whether Android lets this app install apps ("Install unknown apps"). */
    fun canInstall(): Boolean

    suspend fun install(file: File): AppResult<Unit>
}

/** The version this phone runs. */
data class InstalledVersion(val code: Long, val name: String)
