package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

private const val TRANSCRIBE_PATH = "/v1/audio/transcriptions"
private const val SPEECH_PATH = "/v1/audio/speech"
private const val MAX_SAMPLES_SECONDS = 60
private const val SLICE_SAMPLES = 4_096

/**
 * Speech to text on the person's speech server. The audio is held in memory until the utterance ends, sent once as a
 * WAV, and dropped: nothing is written to disk (ADR-045). With Server mode off nothing is sent.
 */
class RemoteSpeechToText(private val http: RemoteHttp, private val config: RemoteConfigSource) : SpeechToText {
    override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent> = flow {
        val settings = config.current() ?: return@flow emit(failed(VoiceError.ENGINE_FAILURE))
        val recording = record(audio, format)
        if (recording.isEmpty()) return@flow
        val url = join(settings.speechBaseUrl, TRANSCRIBE_PATH)
        when (val reply = http.post(url, settings.token, upload(recording, format, settings))) {
            is AppResult.Failure -> emit(failed(errorKind(reply.error)))
            is AppResult.Success -> textOf(reply.value)?.let { emit(SpeechEvent.Final(it)) }
        }
    }

    /** Collects frames until the speaker pauses (or the limit), so the upload holds one utterance. */
    private suspend fun record(audio: Flow<ShortArray>, format: PcmFormat): ShortArray {
        val endpointer = EnergyEndpointer(format.sampleRateHz)
        val frames = ArrayList<ShortArray>()
        var total = 0
        val limit = format.sampleRateHz * MAX_SAMPLES_SECONDS
        audio.transformWhile { frame ->
            frames.add(frame)
            total += frame.size
            emit(Unit)
            !endpointer.feed(frame) && total < limit
        }.collect()
        // A recording of only quiet is never uploaded.
        return if (endpointer.heardSpeech) frames.fold(ShortArray(0)) { all, next -> all + next } else ShortArray(0)
    }

    private fun upload(samples: ShortArray, format: PcmFormat, settings: RemoteInferenceSettings) =
        MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "speech.wav", Wav.encode(samples, format).toRequestBody(WAV_TYPE))
            .addFormDataPart("model", settings.sttModel)
            .addFormDataPart("response_format", "json")
            .build()

    private fun textOf(bytes: ByteArray): String? = try {
        Json.parseToJsonElement(bytes.decodeToString()).jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun failed(error: VoiceError) = SpeechEvent.Failed(error)

    private fun errorKind(error: AppError): VoiceError =
        if (error is AppError.Timeout) VoiceError.TIMEOUT else VoiceError.ENGINE_FAILURE

    private companion object {
        val WAV_TYPE = "audio/wav".toMediaType()
    }
}

/**
 * Text to speech on the person's speech server. One request per sentence (the player asks sentence by sentence); the
 * answer is read from the WAV header, so the server's own sample rate is used.
 */
class RemoteSpeechSynthesizer(
    private val http: RemoteHttp,
    private val config: RemoteConfigSource,
) : SpeechSynthesizer {
    override fun synthesize(text: String): Flow<PcmChunk> = flow {
        val settings = config.current() ?: throw VoiceException(VoiceError.ENGINE_FAILURE, "Server mode is off")
        val body = speechBody(text, settings).toRequestBody("application/json".toMediaType())
        when (val reply = http.post(join(settings.speechBaseUrl, SPEECH_PATH), settings.token, body)) {
            is AppResult.Failure -> throw VoiceException(VoiceError.ENGINE_FAILURE, reply.error.message)
            is AppResult.Success -> slices(Wav.decode(reply.value) ?: throw badAudio()).forEach { emit(it) }
        }
    }

    private fun speechBody(text: String, settings: RemoteInferenceSettings) = buildJsonObject {
        put("model", settings.ttsModel)
        put("voice", settings.ttsVoice)
        put("input", text)
        put("response_format", "wav")
    }.toString()

    private fun slices(chunk: PcmChunk): List<PcmChunk> =
        chunk.samples.toList().chunked(SLICE_SAMPLES).map { PcmChunk(it.toShortArray(), chunk.format) }

    private fun badAudio() = VoiceException(VoiceError.ENGINE_FAILURE, "The server's audio was not 16-bit WAV")
}
