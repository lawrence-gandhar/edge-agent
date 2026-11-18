package com.personal.edgeagent.tools

import android.net.Uri
import com.personal.edgeagent.ai.ModelFileImporter
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.UuidIdGenerator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.UUID

private const val SAMPLE_BYTES = 3_000_000

/** The importer on a real device with real files and the real content resolver (file Uris stand in for the picker). */
class ModelImporterDeviceTest {
    private val context = targetContext()
    private val workDir = File(context.cacheDir, "importer-" + UUID.randomUUID().toString().take(8))
    private val importer = ModelFileImporter(File(workDir, "models"), context.contentResolver, UuidIdGenerator)

    @Before
    fun prepare() {
        workDir.mkdirs()
    }

    @After
    fun cleanUp() {
        workDir.deleteRecursively()
    }

    private fun sampleFile(name: String): File = File(workDir, name).apply {
        writeBytes(ByteArray(SAMPLE_BYTES) { (it % 251).toByte() })
    }

    private fun sha256(file: File) =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun aPickedFileIsCopiedIntoThePrivateFolderWithItsRealHash() = runBlocking {
        val source = sampleFile("small.litertlm")
        val imported = (importer.copyIn(Uri.fromFile(source).toString(), "small.litertlm") as AppResult.Success).value
        assertEquals(sha256(source), imported.sha256)
        assertEquals(source.length(), imported.sizeBytes)
        assertTrue(File(imported.path).exists() && File(imported.path).parentFile == importer.folder())
        assertEquals("litert-lm", imported.providerId)
    }

    @Test
    fun aFileThatIsNotALitertlmModelIsRefused() = runBlocking {
        val source = sampleFile("notes.txt")
        assertTrue(importer.copyIn(Uri.fromFile(source).toString(), "notes.txt") is AppResult.Failure)
        assertEquals(0, importer.folder().listFiles()?.size ?: 0)
    }

    @Test
    fun anUnreadableSourceFailsCleanlyInsteadOfCrashing() = runBlocking {
        val missing = File(workDir, "missing.litertlm")
        assertTrue(importer.copyIn(Uri.fromFile(missing).toString(), "missing.litertlm") is AppResult.Failure)
    }

    @Test
    fun aFolderScanFindsOnlyNewModelFiles() = runBlocking {
        importer.folder()
        val placed = File(importer.folder(), "pushed.litertlm").apply { writeBytes(ByteArray(SAMPLE_BYTES) { 7 }) }
        File(importer.folder(), "readme.txt").writeText("not a model")
        val first = (importer.scan(emptySet()) as AppResult.Success).value
        assertEquals(listOf("pushed"), first.map { it.displayName })
        assertEquals(sha256(placed), first.single().sha256)
        val again = (importer.scan(setOf(placed.absolutePath)) as AppResult.Success).value
        assertTrue(again.isEmpty())
    }
}
