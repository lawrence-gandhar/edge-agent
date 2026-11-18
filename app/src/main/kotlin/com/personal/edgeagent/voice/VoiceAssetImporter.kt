package com.personal.edgeagent.voice

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.SafeZip
import com.personal.edgeagent.core.common.Sha256
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.safeFileName
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManifest
import java.io.File
import java.io.InputStream

private const val ARCHIVE_EXTENSION = "zip"
private const val PARTIAL_SUFFIX = ".partial"

/**
 * Gets voice model bundles into the app's private voice-models folder and describes them. A bundle arrives either as a
 * `.zip` the person picked (unpacked safely, then hashed as a whole) or as a folder already placed there (the `adb
 * push` route, which needs an `asset.properties` file naming its kind). Nothing is ever downloaded.
 */
class VoiceAssetImporter(
    private val root: File,
    private val openStream: (sourceUri: String) -> InputStream?,
    private val ids: IdGenerator,
) {
    fun folder(): File = root.apply { mkdirs() }

    suspend fun copyIn(sourceUri: String, displayName: String, kind: VoiceAssetKind): AppResult<VoiceAssetDescriptor> {
        val target = File(folder(), safeFileName(displayName.removeSuffix(".$ARCHIVE_EXTENSION")))
        refusal(displayName, target)?.let { return failure(AppError.InvalidArgument(it)) }
        val result = suspendRunCatching {
            unpack(sourceUri, target)
            describeOrDiscard(target, kind)
        }
        if (result !is AppResult.Success) target.deleteRecursively()
        return result
    }

    private fun refusal(displayName: String, target: File): String? = when {
        !displayName.endsWith(".$ARCHIVE_EXTENSION", ignoreCase = true) ->
            "Only .$ARCHIVE_EXTENSION voice model bundles can be imported"
        target.exists() -> "${target.name} is already imported; delete it first"
        else -> null
    }

    /** Bundle folders in the voice-models folder that are not in [knownPaths] and carry a manifest naming a kind. */
    suspend fun scan(knownPaths: Set<String>): AppResult<List<VoiceAssetDescriptor>> = suspendRunCatching {
        folder().listFiles { file -> file.isDirectory && !file.name.endsWith(PARTIAL_SUFFIX) }.orEmpty()
            .filter { it.absolutePath !in knownPaths }
            .mapNotNull { dir -> manifestOf(dir).kind?.let { describe(dir, it) } }
    }

    private fun unpack(sourceUri: String, target: File) {
        val partial = File(target.parentFile, target.name + PARTIAL_SUFFIX).apply { deleteRecursively() }
        val input = requireNotNull(openStream(sourceUri)) { "Cannot open $sourceUri" }
        try {
            input.use { SafeZip.extract(it, partial) }
            val inner = partial.listFiles().orEmpty().singleOrNull()?.takeIf { it.isDirectory } ?: partial
            check(inner.renameTo(target)) { "Cannot move the unpacked bundle into place" }
        } finally {
            partial.deleteRecursively()
        }
    }

    /** A bundle whose own manifest names a different kind than the one chosen is removed again, not kept. */
    private fun describeOrDiscard(target: File, chosen: VoiceAssetKind): VoiceAssetDescriptor {
        val declared = manifestOf(target).kind
        require(declared == null || declared == chosen) {
            "The bundle says it is a $declared model, but $chosen was chosen"
        }
        return describe(target, chosen)
    }

    private fun describe(dir: File, kind: VoiceAssetKind): VoiceAssetDescriptor {
        val manifest = manifestOf(dir)
        return VoiceAssetDescriptor(
            id = ids.newId(),
            displayName = dir.name,
            kind = kind,
            language = manifest.language,
            version = manifest.version,
            licence = manifest.licence,
            path = dir.absolutePath,
            sizeBytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() },
            sha256 = Sha256.ofDirectory(dir),
        )
    }

    private fun manifestOf(dir: File): VoiceAssetManifest {
        val file = File(dir, VoiceAssetManifest.FILE_NAME)
        return if (file.isFile) VoiceAssetManifest.parse(file.readText()) else VoiceAssetManifest()
    }
}
