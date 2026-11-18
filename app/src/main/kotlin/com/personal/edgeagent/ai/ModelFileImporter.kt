package com.personal.edgeagent.ai

import android.content.ContentResolver
import android.net.Uri
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.Sha256
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.safeFileName
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.models.ModelDescriptor
import java.io.File

private const val MODEL_EXTENSION = "litertlm"

/**
 * Gets model files into the app's private models folder and describes them. A model arrives either from a file the
 * person picked (copied in, hashing as it goes) or from a file already placed in the folder (the `adb push` route).
 * Only `.litertlm` files are accepted. Nothing is ever downloaded: the app has no network permission.
 */
class ModelFileImporter(
    private val modelsDir: File,
    private val resolver: ContentResolver,
    private val ids: IdGenerator,
) {
    fun folder(): File = modelsDir.apply { mkdirs() }

    suspend fun copyIn(sourceUri: String, displayName: String): AppResult<ModelDescriptor> {
        if (!displayName.endsWith(".$MODEL_EXTENSION", ignoreCase = true)) {
            return failure(AppError.InvalidArgument("Only .$MODEL_EXTENSION model files can be imported"))
        }
        val target = File(folder(), safeFileName(displayName))
        return suspendRunCatching {
            val input = requireNotNull(resolver.openInputStream(Uri.parse(sourceUri))) { "Cannot open $sourceUri" }
            val hash = input.use { source -> target.outputStream().use { Sha256.copyAndHash(source, it) } }
            describe(target, hash)
        }
    }

    /** Models already in the folder that are not in [knownPaths] yet. */
    suspend fun scan(knownPaths: Set<String>): AppResult<List<ModelDescriptor>> = suspendRunCatching {
        folder().listFiles { file -> file.extension.equals(MODEL_EXTENSION, ignoreCase = true) }.orEmpty()
            .filter { it.absolutePath !in knownPaths }
            .map { describe(it, Sha256.ofFile(it)) }
    }

    private fun describe(file: File, sha256: String) = ModelDescriptor(
        id = ids.newId(),
        displayName = file.nameWithoutExtension,
        path = file.absolutePath,
        sizeBytes = file.length(),
        sha256 = sha256,
        providerId = ProviderId.LITERT_LM.value,
    )
}
