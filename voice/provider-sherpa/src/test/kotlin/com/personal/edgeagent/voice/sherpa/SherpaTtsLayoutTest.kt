package com.personal.edgeagent.voice.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SherpaTtsLayoutTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun voiceFolder(files: List<String> = emptyList(), withData: Boolean = true): File =
        temp.newFolder().also { dir ->
            files.forEach { File(dir, it).writeText("x") }
            if (withData) File(dir, "espeak-ng-data").mkdir()
        }

    @Test
    fun aCompleteVoiceIsResolved() {
        val folder = voiceFolder(listOf("en_US-voice.onnx", "tokens.txt", "asset.properties"))
        val layout = SherpaTtsLayout.resolve(folder)!!
        assertEquals("en_US-voice.onnx", layout.model.name)
        assertEquals("tokens.txt", layout.tokens.name)
        assertEquals("espeak-ng-data", layout.phonemeData.name)
        assertNull(layout.lexicon)
    }

    @Test
    fun fullPrecisionIsPreferredAndALexiconIsPickedUp() {
        val layout = SherpaTtsLayout.resolve(
            voiceFolder(listOf("voice.int8.onnx", "voice.onnx", "tokens.txt", "lexicon.txt")),
        )!!
        assertEquals("voice.onnx", layout.model.name)
        assertEquals("lexicon.txt", layout.lexicon!!.name)
    }

    @Test
    fun anInt8OnlyVoiceIsUsed() {
        val layout = SherpaTtsLayout.resolve(voiceFolder(listOf("v.int8.onnx", "tokens.txt")))!!
        assertEquals("v.int8.onnx", layout.model.name)
    }

    @Test
    fun aMissingPartMeansNoVoice() {
        assertNull("no model", SherpaTtsLayout.resolve(voiceFolder(listOf("tokens.txt"))))
        assertNull("no tokens", SherpaTtsLayout.resolve(voiceFolder(listOf("v.onnx"))))
        val noData = voiceFolder(listOf("v.onnx", "tokens.txt"), withData = false)
        assertNull("no phonemiser data", SherpaTtsLayout.resolve(noData))
        assertNotNull(SherpaTtsLayout.resolve(voiceFolder(listOf("v.onnx", "tokens.txt"))))
    }

    @Test
    fun floatAudioBecomesClampedSixteenBitSamples() {
        val pcm = SherpaSpeechSynthesizer.pcm16(floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f, 2f, -2f))
        assertEquals(listOf<Short>(0, 16383, -16383, 32767, -32767, 32767, -32767), pcm.toList())
    }
}
