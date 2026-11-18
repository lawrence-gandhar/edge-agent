package com.personal.edgeagent.core.common

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

private const val BUFFER_BYTES = 1024 * 1024
private const val BYTE_MASK = 0xff

/**
 * The one SHA-256 implementation in the app. Model and voice-model imports, and every later integrity check, use it, so
 * a file is hashed the same way everywhere and the result can be compared with a published value.
 */
object Sha256 {
    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and BYTE_MASK) }

    fun hexOf(text: String): String = hex(digest().digest(text.toByteArray(Charsets.UTF_8)))

    /** Copies [input] to [output] and returns the hash of what was copied, reading the data once. */
    fun copyAndHash(input: InputStream, output: OutputStream): String = hashing(input) { buffer, count ->
        output.write(buffer, 0, count)
    }

    fun ofFile(file: File): String = file.inputStream().use { hashing(it) { _, _ -> } }

    private fun hashing(input: InputStream, onChunk: (ByteArray, Int) -> Unit): String {
        val digest = digest()
        val buffer = ByteArray(BUFFER_BYTES)
        generateSequence { input.read(buffer).takeIf { it > 0 } }.forEach { count ->
            digest.update(buffer, 0, count)
            onChunk(buffer, count)
        }
        return hex(digest.digest())
    }

    /**
     * One hash for a whole folder: every file's relative path and content hash, in a fixed order. A changed, added,
     * removed or renamed file changes it; the order the files were written in does not.
     */
    fun ofDirectory(directory: File): String {
        val lines = directory.walkTopDown().filter { it.isFile }
            .map { relativeName(directory, it) to ofFile(it) }
            .sortedBy { it.first }
            .joinToString("\n") { (name, hash) -> "$name\u0000$hash" }
        return hexOf(lines)
    }

    private fun relativeName(root: File, file: File): String = file.relativeTo(root).path.replace('\\', '/')

    private fun digest(): MessageDigest = MessageDigest.getInstance("SHA-256")
}
