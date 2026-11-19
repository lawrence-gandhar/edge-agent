package com.personal.edgeagent.presentation.privacy

import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import com.personal.edgeagent.domain.privacy.KeyProtectionLevel
import com.personal.edgeagent.domain.privacy.PrivacyFacts

private const val KILOBYTE = 1_024L
private const val MEGABYTE = KILOBYTE * KILOBYTE

/** Everything the Privacy Dashboard shows, already in words. Pure, so the wording is unit tested. */
data class PrivacyReport(
    val verdict: String,
    val network: List<String>,
    val storage: List<String>,
    val retention: List<String>,
    val encryption: List<String>,
    val permissions: List<String>,
)

/** The inputs the report is built from; the view model gathers them from the settings, memory and the system. */
data class PrivacyInputs(
    val facts: PrivacyFacts,
    val networkPolicy: NetworkPolicy,
    val tiers: List<TierSummary>,
    val retention: RetentionSettings,
    val modelBytes: Long,
    /** The wake word is on and agreed to: the phone is listening for the phrase while its notification shows. */
    val wakeWordOn: Boolean = false,
    /** The host the models run on while "My server" is on (ADR-050); null while everything runs on this phone. */
    val serverHost: String? = null,
    /** The host the person agreed to look for new app versions at (ADR-051); null when updates are not set up. */
    val updateHost: String? = null,
)

/** What the person is told about the microphone (ADR-045): sound becomes text on the phone and goes nowhere else. */
const val VOICE_AUDIO_LINE =
    "Voice: sound is turned into text on this phone and is never saved or sent; answers are read aloud by a voice on this phone"

fun voiceLine(serverHost: String?): String =
    if (serverHost == null) {
        VOICE_AUDIO_LINE
    } else {
        "Voice: while you speak, sound is sent to $serverHost (your server) " +
            "to be turned into text, and answers are read aloud by its voice; the app never saves sound"
    }

const val WAKE_WORD_OFF_LINE = "Wake word: off. The microphone is open only while you speak to the app"
const val WAKE_WORD_ON_LINE =
    "Wake word: on. The microphone listens for the phrase on this phone while its notification shows; nothing is kept"

object PrivacyText {
    fun report(inputs: PrivacyInputs): PrivacyReport = PrivacyReport(
        verdict = verdict(inputs),
        network = network(inputs),
        storage = storage(inputs),
        retention = retention(inputs.retention),
        encryption = encryption(inputs.facts),
        permissions = inputs.facts.requestedPermissions.map { it.removePrefix("android.permission.") },
    )

    fun verdict(inputs: PrivacyInputs): String = when {
        inputs.serverHost != null -> "My server is ON: your requests and voice are sent to ${inputs.serverHost}"
        inputs.facts.requestsInternet ->
            "Local only right now. The app can reach the network only if you turn on My server"
        else -> "Local only: this app cannot use the network"
    }

    private fun network(inputs: PrivacyInputs): List<String> = listOf(
        "Network permission: ${if (inputs.facts.requestsInternet) "requested" else "not requested"}",
        "Models run: ${inputs.serverHost?.let { "on your server, $it" } ?: "on this phone"}",
        "Web search from agents: ${policyText(inputs.networkPolicy)}",
        inputs.updateHost?.let { "App updates: looks for new versions at $it (your server); nothing about you is sent" }
            ?: "App updates: not set up",
    )

    fun policyText(policy: NetworkPolicy): String = when (policy) {
        NetworkPolicy.DISABLED -> "off"
        NetworkPolicy.ASK_EACH_TIME -> "asks you each time"
        NetworkPolicy.ALLOWED -> "allowed"
    }

    private fun storage(inputs: PrivacyInputs): List<String> =
        listOf("Database: ${size(inputs.facts.databaseBytes)}", "Imported models: ${size(inputs.modelBytes)}") +
            inputs.tiers.map { "${it.tier.label}: ${it.count} items, ${size(it.sizeBytes)}" } +
            voiceLine(inputs.serverHost) + wakeWordLine(inputs.wakeWordOn)

    private fun wakeWordLine(on: Boolean): String = if (on) WAKE_WORD_ON_LINE else WAKE_WORD_OFF_LINE

    private fun retention(settings: RetentionSettings): List<String> = listOf(
        "Conversation: ${days(settings.conversationDays)}",
        "Long-term memory: ${days(settings.longTermDays)}",
        "Execution history: ${days(settings.executionDays)}",
    )

    private fun encryption(facts: PrivacyFacts): List<String> = listOf(
        "Sensitive fields: encrypted with a key kept in the Android Keystore",
        "Key protection: ${protection(facts.keyProtection)}",
        "Backups: ${if (facts.backupAllowed) "allowed" else "off, your data does not leave the phone"}",
    )

    private fun protection(level: KeyProtectionLevel): String = when (level) {
        KeyProtectionLevel.HARDWARE -> "hardware-backed"
        KeyProtectionLevel.SOFTWARE -> "software only (normal on an emulator)"
        KeyProtectionLevel.UNKNOWN -> "could not be read"
    }

    fun days(days: Int?): String = if (days == null) "kept until you delete it" else "kept $days days"

    fun size(bytes: Long): String = when {
        bytes < KILOBYTE -> "$bytes B"
        bytes < MEGABYTE -> "%.1f KB".format(java.util.Locale.ENGLISH, bytes / KILOBYTE.toDouble())
        else -> "%.1f MB".format(java.util.Locale.ENGLISH, bytes / MEGABYTE.toDouble())
    }
}
