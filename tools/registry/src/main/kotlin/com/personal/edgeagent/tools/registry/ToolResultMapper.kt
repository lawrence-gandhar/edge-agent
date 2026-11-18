package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The single mapping from a module's [AppResult] to a [ToolResult] (docs/CODING_STANDARDS.md section 1). */
object ToolResultMapper {
    /** For modules that return a JSON document as text (screen content, notification list, device status). */
    fun fromJsonText(result: AppResult<String>): ToolResult = when (result) {
        is AppResult.Success -> ToolResult.Success(parse(result.value))
        is AppResult.Failure -> fromError(result.error)
    }

    /** For actions that return nothing: success is `{"ok":true}`. */
    fun fromUnit(result: AppResult<Unit>): ToolResult = when (result) {
        is AppResult.Success -> ToolResult.Success(buildJsonObject { put("ok", true) })
        is AppResult.Failure -> fromError(result.error)
    }

    /** For actions that report one value, such as the package that was opened. */
    fun fromValue(result: AppResult<String>, key: String): ToolResult = when (result) {
        is AppResult.Success -> ToolResult.Success(buildJsonObject { put(key, result.value) })
        is AppResult.Failure -> fromError(result.error)
    }

    fun fromError(error: AppError): ToolResult = when (error) {
        is AppError.Blocked -> ToolResult.Denied(error.message)
        is AppError.ApprovalRequired -> failure(ToolErrorCode.APPROVAL_REQUIRED, error)
        is AppError.PermissionRequired -> failure(ToolErrorCode.PERMISSION_REQUIRED, error)
        is AppError.Unavailable -> failure(ToolErrorCode.CAPABILITY_UNAVAILABLE, error)
        is AppError.InvalidArgument -> failure(ToolErrorCode.INVALID_ARGS, error)
        is AppError.Timeout -> failure(ToolErrorCode.TIMEOUT, error, retryable = true)
        is AppError.StateContention -> failure(ToolErrorCode.EXECUTION_FAILED, error, retryable = true)
        is AppError.Unknown -> failure(ToolErrorCode.EXECUTION_FAILED, error)
    }

    private fun failure(code: ToolErrorCode, error: AppError, retryable: Boolean = false) =
        ToolResult.Failure(code, error.message, retryable)

    private fun parse(text: String): JsonElement = try {
        AppJson.instance.parseToJsonElement(text)
    } catch (_: SerializationException) {
        JsonPrimitive(text)
    }
}
