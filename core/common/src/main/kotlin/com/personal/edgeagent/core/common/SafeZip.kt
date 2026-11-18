package com.personal.edgeagent.core.common

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

private const val KIBIBYTE = 1024L
private const val DEFAULT_MAX_ENTRIES = 2_000
private const val DEFAULT_MAX_GIBIBYTES = 4L
private const val ENTRY_BUFFER_BYTES = 64 * 1024

/** Bounds that keep a hostile or broken archive from filling the phone. */
data class ZipLimits(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxTotalBytes: Long = DEFAULT_MAX_GIBIBYTES * KIBIBYTE * KIBIBYTE * KIBIBYTE,
)

/** Unpacks a zip into a folder and refuses anything that would land outside it or grow past the limits. */
object SafeZip {
    /** Returns the number of files written. Throws [IOException] on a path that escapes [target] or on a limit. */
    fun extract(input: InputStream, target: File, limits: ZipLimits = ZipLimits()): Int {
        val root = target.canonicalFile.apply { mkdirs() }
        val progress = Progress(limits)
        ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry -> unpack(zip, entry, root, progress) }
        }
        return progress.files
    }

    private fun unpack(zip: ZipInputStream, entry: ZipEntry, root: File, progress: Progress) {
        val destination = destinationOf(root, entry)
        if (entry.isDirectory) {
            destination.mkdirs()
        } else {
            progress.startFile()
            writeEntry(zip, destination, progress)
        }
    }

    private fun destinationOf(root: File, entry: ZipEntry): File {
        val destination = File(root, entry.name).canonicalFile
        val inside = destination.path == root.path || destination.path.startsWith(root.path + File.separator)
        if (!inside) throw IOException("The archive tries to write outside its folder: ${entry.name}")
        return destination
    }

    private fun writeEntry(zip: ZipInputStream, destination: File, progress: Progress) {
        destination.parentFile?.mkdirs()
        destination.outputStream().use { output ->
            val buffer = ByteArray(ENTRY_BUFFER_BYTES)
            generateSequence { zip.read(buffer).takeIf { it > 0 } }.forEach { count ->
                progress.add(count)
                output.write(buffer, 0, count)
            }
        }
    }

    /** What has been written so far, checked against the limits as it grows. */
    private class Progress(private val limits: ZipLimits) {
        var files = 0
            private set
        private var bytes = 0L

        fun startFile() {
            files++
            if (files > limits.maxEntries) throw IOException("The archive holds too many files")
        }

        fun add(count: Int) {
            bytes += count
            if (bytes > limits.maxTotalBytes) throw IOException("The archive is larger than the allowed size")
        }
    }
}
