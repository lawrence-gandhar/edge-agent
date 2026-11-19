package com.personal.edgeagent.update

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.update.UpdateOffer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

private val SHA256 = Regex("[0-9a-f]{64}")

/** Why the file was refused; the message is what the person is told. */
private class ManifestProblem(reason: String) : Exception(reason)

private fun <T> T?.orProblem(reason: String): T = this ?: throw ManifestProblem(reason)

/** Reads the `version.json` the person's server publishes; anything missing or odd is refused with a reason. */
object VersionManifest {
    fun parse(json: String): AppResult<UpdateOffer> = try {
        AppResult.Success(offerOf(rootOf(json)))
    } catch (problem: ManifestProblem) {
        failure(AppError.InvalidArgument("The update file on the server is not valid: ${problem.message}"))
    }

    private fun rootOf(json: String): JsonObject =
        (runCatching { AppJson.instance.parseToJsonElement(json) }.getOrNull() as? JsonObject)
            .orProblem("it is not a JSON object")

    private fun offerOf(root: JsonObject): UpdateOffer = UpdateOffer(
        versionCode = root.number("versionCode").orProblem("versionCode is missing"),
        versionName = root.text("versionName").orProblem("versionName is missing"),
        apk = root.text("apk")?.takeIf(::isRelativePath).orProblem("apk must be a file name on the same server"),
        sizeBytes = root.number("sizeBytes").orProblem("sizeBytes is missing"),
        sha256 = root.text("sha256")?.lowercase()?.takeIf { SHA256.matches(it) }.orProblem("sha256 is not valid"),
        notes = root.text("notes").orEmpty(),
    )

    /** A plain relative path: no scheme, no leading slash, no way out of the folder. */
    private fun isRelativePath(path: String): Boolean =
        "://" !in path && !path.startsWith("/") && ".." !in path && "\\" !in path

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.number(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
}
