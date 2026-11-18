package com.personal.edgeagent.privacy

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.platform.KeyProtection
import com.personal.edgeagent.core.platform.KeystoreSecretKeyProvider
import com.personal.edgeagent.domain.privacy.KeyProtectionLevel
import com.personal.edgeagent.domain.privacy.PrivacyFacts
import com.personal.edgeagent.domain.privacy.PrivacyInspector
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File

private const val INTERNET = "android.permission.INTERNET"

/** Asks the package manager what the installed app requests, so the screen shows facts, not a promise. */
class AndroidPrivacyInspector(
    private val context: Context,
    private val keys: KeystoreSecretKeyProvider,
    private val io: CoroutineDispatcher,
) : PrivacyInspector {
    override suspend fun inspect(): PrivacyFacts = withContext(io) {
        val permissions = requestedPermissions()
        PrivacyFacts(
            requestsInternet = INTERNET in permissions,
            requestedPermissions = permissions.sorted(),
            keyProtection = keys.protection().toLevel(),
            backupAllowed = context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0,
            databaseBytes = databaseBytes(),
        )
    }

    private fun requestedPermissions(): List<String> {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.toList().orEmpty()
    }

    private fun databaseBytes(): Long = context.getDatabasePath(EdgeAgentDatabase.NAME).parentFile
        ?.listFiles { file: File -> file.name.startsWith(EdgeAgentDatabase.NAME) }
        ?.sumOf { it.length() } ?: 0L

    private fun KeyProtection.toLevel(): KeyProtectionLevel = when (this) {
        KeyProtection.HARDWARE -> KeyProtectionLevel.HARDWARE
        KeyProtection.SOFTWARE -> KeyProtectionLevel.SOFTWARE
        KeyProtection.UNKNOWN -> KeyProtectionLevel.UNKNOWN
    }
}
