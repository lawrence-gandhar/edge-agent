package com.personal.edgeagent.voice

import com.personal.edgeagent.core.testing.FakePermissionStatusSource
import com.personal.edgeagent.core.testing.InMemoryVoiceAssetStore
import com.personal.edgeagent.core.testing.fakeVoiceAsset
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeechPreconditionsTest {
    private val microphone = FakePermissionStatusSource(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED))
    private val store = InMemoryVoiceAssetStore()
    private val preconditions = SpeechPreconditions(microphone, store)

    @Test
    fun withoutTheMicrophonePermissionListeningIsRefusedFirst() = runTest {
        microphone.statuses = mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.DENIED)
        store.upsert(fakeVoiceAsset("stt", VoiceAssetKind.STT))
        assertEquals(VoiceError.PERMISSION_DENIED, preconditions.check())
    }

    @Test
    fun withoutASpeechModelListeningIsRefused() = runTest {
        store.upsert(fakeVoiceAsset("tts", VoiceAssetKind.TTS))
        assertEquals("a text-to-speech model is not a recogniser", VoiceError.MODEL_MISSING, preconditions.check())
    }

    @Test
    fun withBothListeningMayStart() = runTest {
        store.upsert(fakeVoiceAsset("stt", VoiceAssetKind.STT))
        assertNull(preconditions.check())
    }
}
