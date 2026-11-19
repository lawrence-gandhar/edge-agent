package com.personal.edgeagent.update

import com.personal.edgeagent.domain.update.UpdateOffer
import java.io.File
import java.security.MessageDigest

private const val BUFFER_BYTES = 64 * 1024

/** The file checks that need no Android: the size and the SHA-256 the server published. */
object ApkChecks {
    /** Why [file] is not the release [offer] describes, or null when it is. */
    fun problem(file: File, offer: UpdateOffer): String? = when {
        file.length() != offer.sizeBytes ->
            "The downloaded file is the wrong size (${file.length()} instead of ${offer.sizeBytes})"
        sha256(file) != offer.sha256 -> "The downloaded file does not match its checksum"
        else -> null
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
