package com.personal.edgeagent.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceAssetManifestTest {
    @Test
    fun readsAllFields() {
        val manifest = VoiceAssetManifest.parse("kind=stt\nlanguage=en\nversion=2023-06-26\nlicence=Apache-2.0\n")
        assertEquals(VoiceAssetKind.STT, manifest.kind)
        assertEquals("en", manifest.language)
        assertEquals("2023-06-26", manifest.version)
        assertEquals("Apache-2.0", manifest.licence)
    }

    @Test
    fun missingFieldsReadAsUnknown() {
        val manifest = VoiceAssetManifest.parse("kind=TTS")
        assertEquals(VoiceAssetKind.TTS, manifest.kind)
        assertEquals(VoiceAssetManifest.UNKNOWN, manifest.language)
        assertEquals(VoiceAssetManifest.UNKNOWN, manifest.licence)
    }

    @Test
    fun anUnknownKindOrEmptyTextGivesNoKind() {
        assertNull(VoiceAssetManifest.parse("kind=music").kind)
        assertNull(VoiceAssetManifest.parse("").kind)
        assertEquals(VoiceAssetManifest.UNKNOWN, VoiceAssetManifest.parse("language=  ").language)
    }
}
