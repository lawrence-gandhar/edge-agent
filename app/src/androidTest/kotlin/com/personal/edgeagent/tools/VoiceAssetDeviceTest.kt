package com.personal.edgeagent.tools

import android.net.Uri
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.Sha256
import com.personal.edgeagent.core.common.UuidIdGenerator
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.voice.DefaultVoiceAssetManagement
import com.personal.edgeagent.voice.VoiceAssetImporter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val WEIGHTS_BYTES = 2_000_000

/**
 * Voice bundles on a real device: the real content resolver (file Uris stand in for the picker), real files, and the
 * whole path from a picked zip to a verified, then tampered, then deleted bundle. The Room table has its own test.
 */
class VoiceAssetDeviceTest {
    private val context = targetContext()
    private val workDir = File(context.cacheDir, "voice-" + UUID.randomUUID().toString().take(8))
    private val store = MemoryVoiceAssetStore()
    private val importer = VoiceAssetImporter(
        File(workDir, "voice-models"),
        { uri -> context.contentResolver.openInputStream(Uri.parse(uri)) },
        UuidIdGenerator,
    )
    private val management = DefaultVoiceAssetManagement(store, importer, DefaultDispatcherProvider)

    @Before
    fun prepare() {
        workDir.mkdirs()
    }

    @After
    fun cleanUp() {
        workDir.deleteRecursively()
    }

    private fun bundle(name: String): File = File(workDir, name).also { zipFile ->
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("asset.properties"))
            zip.write("kind=stt\nlanguage=en\nversion=1\nlicence=Apache-2.0\n".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("model/encoder.onnx"))
            zip.write(ByteArray(WEIGHTS_BYTES) { (it % 251).toByte() })
            zip.closeEntry()
        }
    }

    private fun uriOf(file: File) = Uri.fromFile(file).toString()

    @Test
    fun aPickedZipIsUnpackedHashedStoredAndVerified() = runBlocking {
        val asset = (management.importFrom(uriOf(bundle("english.zip")), "english.zip", VoiceAssetKind.STT)
            as AppResult.Success).value
        assertEquals(Sha256.ofDirectory(File(asset.path)), asset.sha256)
        assertTrue(File(asset.path, "model/encoder.onnx").length() == WEIGHTS_BYTES.toLong())
        assertEquals(listOf(asset), store.observeAll().first())
        assertEquals(VoiceAssetCheck.Verified, management.verify(asset.id))
    }

    @Test
    fun oneChangedByteIsDetectedAndDeleteRemovesEverything() = runBlocking {
        val asset = (management.importFrom(uriOf(bundle("tamper.zip")), "tamper.zip", VoiceAssetKind.STT)
            as AppResult.Success).value
        File(asset.path, "model/encoder.onnx").appendBytes(byteArrayOf(1))
        assertEquals(VoiceAssetCheck.Changed, management.verify(asset.id))

        management.delete(asset.id)
        assertTrue(!File(asset.path).exists())
        assertTrue(store.observeAll().first().isEmpty())
        assertEquals(VoiceAssetCheck.Missing, management.verify(asset.id))
    }

    @Test
    fun aNonZipAndAnUnreadableSourceFailWithoutLeavingFiles() = runBlocking {
        val notes = File(workDir, "notes.txt").apply { writeText("hello") }
        assertTrue(management.importFrom(uriOf(notes), "notes.txt", VoiceAssetKind.STT) is AppResult.Failure)
        val missing = File(workDir, "missing.zip")
        assertTrue(management.importFrom(uriOf(missing), "missing.zip", VoiceAssetKind.STT) is AppResult.Failure)
        assertEquals(0, importer.folder().listFiles()?.size ?: 0)
    }

    @Test
    fun aFolderPushedWithTheScriptIsFoundOnceAndKeepsItsMetadata() = runBlocking {
        val pushed = File(importer.folder(), "tts-en").apply { mkdirs() }
        File(pushed, "asset.properties").writeText("kind=TTS\nlanguage=en\nversion=2\nlicence=MIT\n")
        File(pushed, "voice.onnx").writeBytes(ByteArray(1_000) { 3 })
        val first = (management.importFromAppFolder() as AppResult.Success).value
        assertEquals(VoiceAssetKind.TTS, first.single().kind)
        assertEquals("MIT", first.single().licence)
        assertTrue((management.importFromAppFolder() as AppResult.Success).value.isEmpty())
    }
}
