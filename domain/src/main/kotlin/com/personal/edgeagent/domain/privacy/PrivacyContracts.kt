package com.personal.edgeagent.domain.privacy

/** Where the encryption key lives. A phone should report hardware; an emulator reports software. */
enum class KeyProtectionLevel { HARDWARE, SOFTWARE, UNKNOWN }

/** What the installed app can be shown to do with the person's data, read from the system and never assumed. */
data class PrivacyFacts(
    val requestsInternet: Boolean,
    val requestedPermissions: List<String>,
    val keyProtection: KeyProtectionLevel,
    val backupAllowed: Boolean,
    val databaseBytes: Long,
)

/** Reads [PrivacyFacts] from the operating system (package manager, keystore, files). */
fun interface PrivacyInspector {
    suspend fun inspect(): PrivacyFacts
}
