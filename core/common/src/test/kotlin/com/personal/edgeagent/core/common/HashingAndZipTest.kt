package com.personal.edgeagent.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HashingAndZipTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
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
    fun hashesMatchTheKnownSha256OfAbc() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hexOf("abc"))
        val copy = ByteArrayOutputStream()
        val hash = Sha256.copyAndHash(ByteArrayInputStream("abc".toByteArray()), copy)
        assertEquals(Sha256.hexOf("abc"), hash)
        assertEquals("abc", copy.toString())
    }

    @Test
    fun aFileAndItsCopyHaveTheSameHash() {
        val file = temp.newFile().apply { writeText("abc") }
        assertEquals(Sha256.hexOf("abc"), Sha256.ofFile(file))
    }

    @Test
    fun aFolderHashChangesWithContentNameAndAddedFiles() {
        val dir = temp.newFolder()
        File(dir, "a.txt").writeText("1")
        File(dir, "sub").mkdirs()
        File(dir, "sub/b.txt").writeText("2")
        val before = Sha256.ofDirectory(dir)
        assertEquals(before, Sha256.ofDirectory(dir))

        File(dir, "sub/b.txt").writeText("3")
        val edited = Sha256.ofDirectory(dir)
        assertNotEquals(before, edited)

        File(dir, "sub/b.txt").renameTo(File(dir, "sub/c.txt"))
        assertNotEquals(edited, Sha256.ofDirectory(dir))

        File(dir, "extra").writeText("")
        assertNotEquals(before, Sha256.ofDirectory(dir))
    }

    @Test
    fun theSameFilesHashTheSameWhateverTheFolderIsCalled() {
        val one = temp.newFolder().also { File(it, "a").writeText("x") }
        val two = temp.newFolder().also { File(it, "a").writeText("x") }
        assertEquals(Sha256.ofDirectory(one), Sha256.ofDirectory(two))
    }

    @Test
    fun extractsFilesAndFolders() {
        val target = temp.newFolder()
        val archive = zipOf("m/tokens.txt" to "t", "m/model.onnx" to "weights")
        val count = SafeZip.extract(ByteArrayInputStream(archive), target)
        assertEquals(2, count)
        assertEquals("weights", File(target, "m/model.onnx").readText())
    }

    @Test
    fun refusesAPathThatEscapesTheFolder() {
        val target = temp.newFolder()
        assertThrows(IOException::class.java) {
            SafeZip.extract(ByteArrayInputStream(zipOf("../evil.txt" to "x")), target)
        }
        assertEquals(false, File(target.parentFile, "evil.txt").exists())
    }

    @Test
    fun refusesTooManyFilesAndTooManyBytes() {
        val many = zipOf("a" to "1", "b" to "2", "c" to "3")
        assertThrows(IOException::class.java) {
            SafeZip.extract(ByteArrayInputStream(many), temp.newFolder(), ZipLimits(maxEntries = 2))
        }
        val big = zipOf("a" to "123456")
        assertThrows(IOException::class.java) {
            SafeZip.extract(ByteArrayInputStream(big), temp.newFolder(), ZipLimits(maxTotalBytes = 5))
        }
    }
}
