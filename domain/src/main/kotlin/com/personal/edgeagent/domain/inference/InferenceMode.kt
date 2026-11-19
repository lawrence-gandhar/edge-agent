package com.personal.edgeagent.domain.inference

import kotlinx.coroutines.flow.StateFlow

/**
 * Where the models run. Exactly one mode is active at a time and it covers the language model, speech to text and
 * text to speech together (ADR-050). LOCAL is the default and never touches the network.
 */
enum class InferenceMode { LOCAL, REMOTE }

/**
 * The self-hosted server used in [InferenceMode.REMOTE]: an Ollama endpoint for the language model and an
 * OpenAI-compatible speech endpoint (Speaches) for transcription and spoken replies.
 */
data class RemoteInferenceSettings(
    /** Where Ollama is. Empty until the person enters it: there is no built-in address. */
    val baseUrl: String = "",
    val model: String = DEFAULT_MODEL,
    /** Where the speech server is. Optional: empty means only the language model runs on the server. */
    val speechBaseUrl: String = "",
    val sttModel: String = DEFAULT_STT_MODEL,
    val ttsModel: String = DEFAULT_TTS_MODEL,
    val ttsVoice: String = DEFAULT_TTS_VOICE,
    /** Optional bearer token for a server behind an authenticating proxy. Empty means none. */
    val token: String = "",
    /** The pair of server addresses the person agreed to send data to. Changing an address asks again. */
    val consentedTo: String = "",
    /** Addresses saved before, newest first, offered as one-tap choices (an ngrok address changes often). */
    val recentAddresses: List<String> = emptyList(),
) {
    /** What the consent covers: both addresses, so pointing either one somewhere new needs a new agreement. */
    val consentKey: String get() = "${baseUrl.trim()}|${speechBaseUrl.trim()}"

    val hasSpeechServer: Boolean get() = speechBaseUrl.isNotBlank()
    val isConsented: Boolean get() = consentedTo.isNotEmpty() && consentedTo == consentKey

    companion object {
        const val DEFAULT_MODEL = "gemma3:4b"
        const val DEFAULT_STT_MODEL = "Systran/faster-whisper-small"
        const val DEFAULT_TTS_MODEL = "speaches-ai/Kokoro-82M-v1.0-ONNX"
        const val DEFAULT_TTS_VOICE = "af_heart"
    }
}

/** Whether the active connection answered the last time it was checked. */
enum class ConnectionHealth { UNKNOWN, CHECKING, CONNECTED, UNREACHABLE }

/** What the connection chip shows: the active mode, where it points, and whether it answers. */
data class ConnectionState(
    val mode: InferenceMode = InferenceMode.LOCAL,
    /** The host the data goes to in REMOTE mode; empty in LOCAL mode. */
    val host: String = "",
    val health: ConnectionHealth = ConnectionHealth.UNKNOWN,
    val detail: String = "",
)

sealed interface SwitchResult {
    data object Switched : SwitchResult

    /** Turning the server on needs the person's agreement to send prompts and microphone audio to [host]. */
    data class NeedsConsent(val host: String) : SwitchResult
    data class Refused(val reason: String) : SwitchResult
}

/**
 * The one place the mode changes. Switching cancels nothing silently and never falls back: if the server is
 * unreachable the state says so and the mode stays what the person chose.
 */
interface InferenceModeController {
    val state: StateFlow<ConnectionState>

    suspend fun switchTo(mode: InferenceMode): SwitchResult

    /** Records the person's agreement for the server addresses currently saved. */
    suspend fun grantConsent()

    /** Asks the server whether it answers and updates [state]. In LOCAL mode this does nothing (no network). */
    suspend fun check()

    /**
     * The "Test connection" button: asks the saved addresses whether they answer, in either mode. It only reads what
     * models the servers list; no prompt, no audio and no personal data is sent.
     */
    suspend fun test(): ConnectionReport
}

/** What a connection test found. A null problem means that server is fine. */
data class ConnectionReport(val languageProblem: String?, val speechProblem: String?) {
    val languageOk: Boolean get() = languageProblem == null
    val speechOk: Boolean get() = speechProblem == null
}

private const val MAX_RECENT_ADDRESSES = 10

/** The history with [urls] put first (blanks skipped, repeats merged), keeping the newest [MAX_RECENT_ADDRESSES]. */
fun List<String>.withRecent(vararg urls: String): List<String> =
    (urls.map { it.trim() }.filter { it.isNotEmpty() } + this).distinct().take(MAX_RECENT_ADDRESSES)

/** The host part of an address ("http://10.0.2.2:11434/x" gives "10.0.2.2:11434"); blank when there is none. */
fun hostOf(url: String): String = url.trim().substringAfter("://").substringBefore('/').substringBefore('?')

/**
 * Why this address is risky, or null. Plain HTTP is fine on a home or office network or the emulator's own alias,
 * but readable by others anywhere else, so it is only a warning (the person's own server is theirs to configure).
 */
fun addressWarning(url: String): String? {
    val trimmed = url.trim()
    val schemeOk = trimmed.startsWith("http://") || trimmed.startsWith("https://")
    return when {
        trimmed.isEmpty() -> "Enter the server address"
        !schemeOk -> "The address must start with http:// or https://"
        trimmed.startsWith("http://") && !isPrivateHost(hostOf(trimmed).substringBefore(':')) ->
            "Plain http:// to a public address can be read by others; use https:// (for example through a reverse proxy)"
        else -> null
    }
}

private const val PRIVATE_172_FROM = 16
private const val PRIVATE_172_TO = 31
private const val IPV4_PARTS = 4
private const val CLASS_A_PRIVATE = 10
private const val LOOPBACK = 127
private const val CLASS_B_FIRST = 172
private const val CLASS_C_FIRST = 192
private const val CLASS_C_SECOND = 168

internal fun isPrivateHost(host: String): Boolean {
    val octets = host.split('.').mapNotNull { it.toIntOrNull() }
    return when {
        host == "localhost" || host.endsWith(".local") || '.' !in host -> true
        octets.size != IPV4_PARTS -> false
        octets[0] == CLASS_A_PRIVATE || octets[0] == LOOPBACK -> true
        octets[0] == CLASS_C_FIRST && octets[1] == CLASS_C_SECOND -> true
        else -> octets[0] == CLASS_B_FIRST && octets[1] in PRIVATE_172_FROM..PRIVATE_172_TO
    }
}
