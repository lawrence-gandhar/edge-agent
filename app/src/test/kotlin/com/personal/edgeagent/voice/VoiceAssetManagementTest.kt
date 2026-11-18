package com.personal.edgeagent.voice

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.InMemoryVoiceAssetStore
import com.personal.edgeagent.core.testing.TestDispatcherProvider
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VoiceAssetManagementTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val archives = mutableMapOf<String, ByteArray>()
    private val counter = object : IdGenerator {
        private var n = 0
        override fun newId() = "id${n++}"
    }
    private val store = InMemoryVoiceAssetStore()
    private val root by lazy { temp.newFolder("voice-models") }
    private val management by lazy {
        DefaultVoiceAssetManagement(
            store,
            VoiceAssetImporter(root, { uri -> archives[uri]?.let(::ByteArrayInputStream) }, counter),
            TestDispatcherProvider(UnconfinedTestDispatcher()),
        )
    }

    private val manifest = "kind=stt\nlanguage=en\nversion=v1\nlicence=Apache-2.0\n"

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun importingAZipUnpacksHashesAndRemembersIt() = runTest {
        archives["u"] = zip("asset.properties" to manifest, "model.onnx" to "weights", "tokens.txt" to "a b")
        val asset = management.importFrom("u", "english-small.zip", VoiceAssetKind.STT).getOrNull()!!
        assertEquals("english-small", asset.displayName)
        assertEquals("en", asset.language)
        assertEquals("Apache-2.0", asset.licence)
        assertEquals(64, asset.sha256.length)
        assertTrue(File(asset.path, "model.onnx").isFile)
        assertEquals(listOf(asset), store.observeAll().first())
    }

    @Test
    fun aSingleTopLevelFolderInsideTheZipIsFlattened() = runTest {
        archives["u"] = zip("inner/model.onnx" to "w", "inner/tokens.txt" to "t")
        val asset = management.importFrom("u", "bundle.zip", VoiceAssetKind.TTS).getOrNull()!!
        assertTrue(File(asset.path, "model.onnx").isFile)
        assertEquals(listOf("bundle"), root.list()!!.toList())
        assertEquals("unknown", asset.licence)
    }

    @Test
    fun aBundleThatNamesAnotherKindIsRefusedAndLeavesNothingBehind() = runTest {
        archives["u"] = zip("asset.properties" to manifest, "model.onnx" to "w")
        val result = management.importFrom("u", "mismatch.zip", VoiceAssetKind.TTS)
        assertTrue(result is AppResult.Failure)
        assertEquals(emptyList<String>(), root.list()!!.toList())
        assertTrue(store.observeAll().first().isEmpty())
    }

    @Test
    fun aBrokenZipOrAnEscapingPathLeavesNothingBehind() = runTest {
        archives["bad"] = zip("../evil.txt" to "x")
        assertTrue(management.importFrom("bad", "bad.zip", VoiceAssetKind.STT) is AppResult.Failure)
        assertTrue(management.importFrom("missing", "gone.zip", VoiceAssetKind.STT) is AppResult.Failure)
        assertEquals(emptyList<String>(), root.list()!!.toList())
        assertFalse(File(root.parentFile, "evil.txt").exists())
    }

    @Test
    fun onlyZipFilesAreAcceptedAndANameCannotBeImportedTwice() = runTest {
        archives["u"] = zip("m" to "1")
        assertTrue(management.importFrom("u", "model.tar.bz2", VoiceAssetKind.STT) is AppResult.Failure)
        assertTrue(management.importFrom("u", "once.zip", VoiceAssetKind.STT) is AppResult.Success)
        assertTrue(management.importFrom("u", "once.zip", VoiceAssetKind.STT) is AppResult.Failure)
    }

    @Test
    fun verifyDetectsAChangedFileAndAMissingFolder() = runTest {
        archives["u"] = zip("model.onnx" to "weights")
        val asset = management.importFrom("u", "m.zip", VoiceAssetKind.VAD).getOrNull()!!
        assertEquals(VoiceAssetCheck.Verified, management.verify(asset.id))

        File(asset.path, "model.onnx").writeText("tampered")
        assertEquals(VoiceAssetCheck.Changed, management.verify(asset.id))

        File(asset.path).deleteRecursively()
        assertEquals(VoiceAssetCheck.Missing, management.verify(asset.id))
        assertEquals(VoiceAssetCheck.Missing, management.verify("unknown-id"))
    }

    @Test
    fun deleteRemovesTheFilesAndTheRow() = runTest {
        archives["u"] = zip("model.onnx" to "w")
        val asset = management.importFrom("u", "m.zip", VoiceAssetKind.STT).getOrNull()!!
        management.delete(asset.id)
        assertFalse(File(asset.path).exists())
        assertTrue(store.observeAll().first().isEmpty())
        management.delete("unknown-id")
    }

    @Test
    fun scanImportsFoldersWithAManifestOnceAndIgnoresTheRest() = runTest {
        File(root, "pushed").apply { mkdirs() }.also {
            File(it, "asset.properties").writeText("kind=TTS\nlanguage=en\n")
            File(it, "voice.onnx").writeText("v")
        }
        File(root, "no-manifest").apply { mkdirs() }.also { File(it, "x").writeText("x") }
        File(root, "half.partial").mkdirs()

        val first = management.importFromAppFolder().getOrNull()!!
        assertEquals(listOf("pushed"), first.map { it.displayName })
        assertEquals(VoiceAssetKind.TTS, first.single().kind)
        assertTrue(management.importFromAppFolder().getOrNull()!!.isEmpty())
    }
}
