package com.personal.edgeagent.voice

import com.personal.edgeagent.core.testing.FakeVoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BundledVoiceModelsTest {
    private val packed = listOf("stt-en-zipformer-20M.zip", "tts-en-ljspeech.zip", "kws-en-gigaspeech.zip", "notes.txt")

    @Test
    fun theKindComesFromTheFileNameAndAnythingElseIsLeftAlone() {
        assertEquals(VoiceAssetKind.STT, kindOfBundledModel("stt-en-zipformer-20M.zip"))
        assertEquals(VoiceAssetKind.TTS, kindOfBundledModel("tts-en-ljspeech.zip"))
        assertEquals(VoiceAssetKind.KWS, kindOfBundledModel("kws-en-gigaspeech.zip"))
        assertNull(kindOfBundledModel("notes.txt"))
    }

    @Test
    fun everyPackedModelIsImportedFromTheAppsOwnAssets() = runTest {
        val management = FakeVoiceAssetManagement()
        BundledVoiceModels({ packed }, management).install()
        val expected = listOf(
            "stt-en-zipformer-20M.zip" to VoiceAssetKind.STT,
            "tts-en-ljspeech.zip" to VoiceAssetKind.TTS,
            "kws-en-gigaspeech.zip" to VoiceAssetKind.KWS,
        )
        assertEquals(expected, management.imported)
    }

    @Test
    fun aModelThatIsAlreadyInstalledIsNotImportedAgain() = runTest {
        val management = FakeVoiceAssetManagement()
        BundledVoiceModels({ packed }, management).install()
        management.imported.clear()
        BundledVoiceModels({ packed }, management).install()
        assertEquals(emptyList<Pair<String, VoiceAssetKind>>(), management.imported)
    }
}
