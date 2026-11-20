package com.personal.edgeagent.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.update.UpdateSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

private val NETWORK_POLICY = stringPreferencesKey("network_policy")
private val STANDING_APPROVALS = stringSetPreferencesKey("standing_approvals")
private val MAX_AGENTS = intPreferencesKey("max_concurrent_agents")
private val MAX_INFERENCE = intPreferencesKey("max_concurrent_inference")
private val RETENTION_DAYS = intPreferencesKey("execution_retention_days")
private val CONVERSATION_DAYS = intPreferencesKey("conversation_retention_days")
private val LONG_TERM_DAYS = intPreferencesKey("long_term_retention_days")
private val RECOVER_ON_BOOT = booleanPreferencesKey("recover_on_boot")
private val SPEAK_REPLIES = booleanPreferencesKey("voice_speak_replies")
private val CALL_TRANSCRIPTS = booleanPreferencesKey("call_transcripts")
private val RUN_SPOKEN = booleanPreferencesKey("voice_run_spoken_requests")
private val SPEECH_SPEED = intPreferencesKey("voice_speech_speed_percent")
private val WAKE_ENABLED = booleanPreferencesKey("voice_wake_enabled")
private val WAKE_CONSENTED = booleanPreferencesKey("voice_wake_consented")
private val WAKE_FROM = intPreferencesKey("voice_wake_from_hour")
private val WAKE_TO = intPreferencesKey("voice_wake_to_hour")

/** Settings persisted with DataStore. Defaults come from [AppSettings], so absent keys are never an error. */
class DataStoreSettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsRepository {
    override val settings: Flow<AppSettings> = dataStore.data
        .catch { cause -> if (cause is IOException) emit(emptyPreferences()) else throw cause }
        .map { it.toSettings() }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { preferences ->
            val updated = transform(preferences.toSettings())
            preferences.write(updated)
            preferences.writeRemote(updated)
            preferences.writeUpdate(updated.update)
        }
    }
}

fun createSettingsDataStore(file: File, scope: CoroutineScope): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })

/** Production factory that hides DataStore behind the domain interface. */
fun createSettingsRepository(file: File, scope: CoroutineScope): SettingsRepository =
    DataStoreSettingsRepository(createSettingsDataStore(file, scope))

private val INFERENCE_MODE = stringPreferencesKey("inference_mode")
private val REMOTE_URL = stringPreferencesKey("remote_ollama_url")
private val REMOTE_MODEL = stringPreferencesKey("remote_model")
private val REMOTE_SPEECH_URL = stringPreferencesKey("remote_speech_url")
private val REMOTE_STT_MODEL = stringPreferencesKey("remote_stt_model")
private val REMOTE_TTS_MODEL = stringPreferencesKey("remote_tts_model")
private val REMOTE_TTS_VOICE = stringPreferencesKey("remote_tts_voice")
private val REMOTE_TOKEN = stringPreferencesKey("remote_token")
private val REMOTE_CONSENT = stringPreferencesKey("remote_consented_to")
private val REMOTE_RECENT = stringPreferencesKey("remote_recent_addresses")

private fun Preferences.toSettings(): AppSettings = withUpdate(withRemote(withVoice(generalSettings())))

private fun Preferences.withRemote(base: AppSettings): AppSettings {
    val defaults = RemoteInferenceSettings()
    return base.copy(
        inferenceMode = InferenceMode.entries.firstOrNull { it.name == this[INFERENCE_MODE] } ?: base.inferenceMode,
        remote = RemoteInferenceSettings(
            baseUrl = this[REMOTE_URL] ?: defaults.baseUrl,
            model = this[REMOTE_MODEL] ?: defaults.model,
            speechBaseUrl = this[REMOTE_SPEECH_URL] ?: defaults.speechBaseUrl,
            sttModel = this[REMOTE_STT_MODEL] ?: defaults.sttModel,
            ttsModel = this[REMOTE_TTS_MODEL] ?: defaults.ttsModel,
            ttsVoice = this[REMOTE_TTS_VOICE] ?: defaults.ttsVoice,
            token = this[REMOTE_TOKEN] ?: defaults.token,
            consentedTo = this[REMOTE_CONSENT] ?: defaults.consentedTo,
            recentAddresses = this[REMOTE_RECENT]?.lines()?.filter { it.isNotBlank() } ?: defaults.recentAddresses,
        ),
    )
}

private fun androidx.datastore.preferences.core.MutablePreferences.writeRemote(settings: AppSettings) {
    this[INFERENCE_MODE] = settings.inferenceMode.name
    this[REMOTE_URL] = settings.remote.baseUrl
    this[REMOTE_MODEL] = settings.remote.model
    this[REMOTE_SPEECH_URL] = settings.remote.speechBaseUrl
    this[REMOTE_STT_MODEL] = settings.remote.sttModel
    this[REMOTE_TTS_MODEL] = settings.remote.ttsModel
    this[REMOTE_TTS_VOICE] = settings.remote.ttsVoice
    this[REMOTE_TOKEN] = settings.remote.token
    this[REMOTE_CONSENT] = settings.remote.consentedTo
    this[REMOTE_RECENT] = settings.remote.recentAddresses.joinToString("\n")
}

private fun Preferences.generalSettings(): AppSettings {
    val defaults = AppSettings()
    return AppSettings(
        networkPolicy = NetworkPolicy.entries.firstOrNull { it.name == this[NETWORK_POLICY] } ?: defaults.networkPolicy,
        maxConcurrentAgents = this[MAX_AGENTS] ?: defaults.maxConcurrentAgents,
        maxConcurrentInference = this[MAX_INFERENCE] ?: defaults.maxConcurrentInference,
        executionRetentionDays = this[RETENTION_DAYS] ?: defaults.executionRetentionDays,
        conversationRetentionDays = this[CONVERSATION_DAYS] ?: defaults.conversationRetentionDays,
        longTermRetentionDays = this[LONG_TERM_DAYS] ?: defaults.longTermRetentionDays,
        recoverOnBoot = this[RECOVER_ON_BOOT] ?: defaults.recoverOnBoot,
        callTranscripts = this[CALL_TRANSCRIPTS] ?: defaults.callTranscripts,
        standingApprovals = this[STANDING_APPROVALS] ?: defaults.standingApprovals,
    )
}

private fun Preferences.withVoice(base: AppSettings): AppSettings {
    val defaults = AppSettings()
    return base.copy(
        speakReplies = this[SPEAK_REPLIES] ?: defaults.speakReplies,
        runSpokenRequests = this[RUN_SPOKEN] ?: defaults.runSpokenRequests,
        speechSpeedPercent = (this[SPEECH_SPEED] ?: defaults.speechSpeedPercent)
            .coerceIn(AppSettings.SPEED_RANGE),
        wakeWordEnabled = this[WAKE_ENABLED] ?: defaults.wakeWordEnabled,
        wakeWordConsented = this[WAKE_CONSENTED] ?: defaults.wakeWordConsented,
        wakeWordFromHour = (this[WAKE_FROM] ?: defaults.wakeWordFromHour).coerceIn(0, AppSettings.HOURS_PER_DAY),
        wakeWordToHour = (this[WAKE_TO] ?: defaults.wakeWordToHour).coerceIn(0, AppSettings.HOURS_PER_DAY),
    )
}

private fun androidx.datastore.preferences.core.MutablePreferences.write(settings: AppSettings) {
    this[NETWORK_POLICY] = settings.networkPolicy.name
    this[MAX_AGENTS] = settings.maxConcurrentAgents
    this[MAX_INFERENCE] = settings.maxConcurrentInference
    this[RETENTION_DAYS] = settings.executionRetentionDays
    this[CONVERSATION_DAYS] = settings.conversationRetentionDays
    this[LONG_TERM_DAYS] = settings.longTermRetentionDays
    this[RECOVER_ON_BOOT] = settings.recoverOnBoot
    this[CALL_TRANSCRIPTS] = settings.callTranscripts
    this[STANDING_APPROVALS] = settings.standingApprovals
    this[SPEAK_REPLIES] = settings.speakReplies
    this[RUN_SPOKEN] = settings.runSpokenRequests
    this[SPEECH_SPEED] = settings.speechSpeedPercent
    this[WAKE_ENABLED] = settings.wakeWordEnabled
    this[WAKE_CONSENTED] = settings.wakeWordConsented
    this[WAKE_FROM] = settings.wakeWordFromHour
    this[WAKE_TO] = settings.wakeWordToHour
}

private val UPDATE_URL = stringPreferencesKey("update_url")
private val UPDATE_CONSENT = stringPreferencesKey("update_consented_to")
private val UPDATE_DAILY = booleanPreferencesKey("update_check_daily")
private val UPDATE_SKIPPED = longPreferencesKey("update_skipped_version_code")
private val UPDATE_NOTIFIED = longPreferencesKey("update_notified_version_code")
private val UPDATE_RECENT = stringPreferencesKey("update_recent_addresses")

private fun Preferences.withUpdate(base: AppSettings): AppSettings {
    val defaults = UpdateSettings()
    return base.copy(
        update = UpdateSettings(
            url = this[UPDATE_URL] ?: defaults.url,
            consentedTo = this[UPDATE_CONSENT] ?: defaults.consentedTo,
            checkDaily = this[UPDATE_DAILY] ?: defaults.checkDaily,
            skippedVersionCode = this[UPDATE_SKIPPED] ?: defaults.skippedVersionCode,
            notifiedVersionCode = this[UPDATE_NOTIFIED] ?: defaults.notifiedVersionCode,
            recentAddresses = this[UPDATE_RECENT]?.lines()?.filter { it.isNotBlank() } ?: defaults.recentAddresses,
        ),
    )
}

private fun androidx.datastore.preferences.core.MutablePreferences.writeUpdate(update: UpdateSettings) {
    this[UPDATE_URL] = update.url
    this[UPDATE_CONSENT] = update.consentedTo
    this[UPDATE_DAILY] = update.checkDaily
    this[UPDATE_SKIPPED] = update.skippedVersionCode
    this[UPDATE_NOTIFIED] = update.notifiedVersionCode
    this[UPDATE_RECENT] = update.recentAddresses.joinToString("\n")
}
