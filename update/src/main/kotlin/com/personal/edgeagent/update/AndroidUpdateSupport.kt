package com.personal.edgeagent.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Same app, same signing key, newer: the checks Android would make anyway, made first so the person gets a reason. */
class PackageArchiveInspector(private val context: Context) : ArchiveInspector {
    override fun problem(file: File, installedVersionCode: Long): String? {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, signatureFlag()) ?: return "The downloaded file is not an app"
        return when {
            archive.packageName != context.packageName -> "The downloaded file is a different app"
            PackageInfoCompat.getLongVersionCode(archive) <= installedVersionCode -> "The downloaded app is not newer"
            signers(archive) != signers(pm.getPackageInfo(context.packageName, signatureFlag())) ->
                "The downloaded app is signed with a different key, so Android would refuse it"
            else -> null
        }
    }

    private fun signatureFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else SIGNATURES_FLAG

    private fun signers(info: PackageInfo): Set<String> = signatures(info).map { it.toCharsString() }.toSet()

    private fun signatures(info: PackageInfo): List<Signature> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            @Suppress("DEPRECATION") // GET_SIGNATURES is the only way to read signers before Android 9.
            info.signatures?.toList().orEmpty()
        }

    private companion object {
        @Suppress("DEPRECATION") // See [signatures].
        const val SIGNATURES_FLAG = PackageManager.GET_SIGNATURES
    }
}

/** Installs through a PackageInstaller session; Android then asks the person to confirm and replaces the app. */
class PackageInstallerGateway(private val context: Context, private val io: CoroutineDispatcher) : ApkInstaller {
    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override suspend fun install(file: File): AppResult<Unit> = withContext(io) {
        try {
            commit(file)
            AppResult.Success(Unit)
        } catch (cause: IOException) {
            failure(AppError.Unavailable("Could not hand the update to Android: ${cause.message}"))
        } catch (cause: SecurityException) {
            failure(AppError.PermissionRequired("Android refused the install: ${cause.message}"))
        }
    }

    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("update.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            session.commit(resultIntent(id).intentSender)
        }
    }

    private fun resultIntent(sessionId: Int): PendingIntent {
        val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
        // Mutable on purpose: Android adds the status and the confirmation screen to it.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getBroadcast(context, sessionId, intent, flags)
    }
}
