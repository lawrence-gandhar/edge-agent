package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import kotlin.math.absoluteValue

/**
 * Arguments that passed [ArgumentValidator]. The constructor is internal: nothing else can make one, so a tool that
 * receives this type is guaranteed to have been given checked, correctly typed values.
 */
class ValidatedArgs internal constructor(private val values: Map<String, Any?>) {
    fun string(name: String): String = values.getValue(name) as String
    fun stringOrNull(name: String): String? = values[name] as String?
    fun int(name: String): Int = values.getValue(name) as Int
    fun intOrNull(name: String): Int? = values[name] as Int?
    fun boolean(name: String): Boolean = values.getValue(name) as Boolean
    fun booleanOrNull(name: String): Boolean? = values[name] as Boolean?
    fun toMap(): Map<String, Any?> = values
}

private val BOOLEAN_WORDS = setOf("true", "false")

/**
 * The single place tool arguments are checked: unknown keys are rejected, types are coerced strictly (a text
 * argument must be text; a whole number may arrive as 5, 5.0 or "5"), and bounds, patterns and choices are enforced.
 */
class ArgumentValidator {
    fun validate(spec: ToolSpec, raw: Map<String, Any?>): AppResult<ValidatedArgs> {
        val unknown = raw.keys - spec.parameters.map { it.name }.toSet()
        if (unknown.isNotEmpty()) return failure(AppError.InvalidArgument("Unknown argument(s): ${unknown.sorted()}"))
        return collect(spec.parameters, raw)
    }

    private fun collect(parameters: List<ToolParam>, raw: Map<String, Any?>): AppResult<ValidatedArgs> {
        val values = mutableMapOf<String, Any?>()
        for (param in parameters) {
            val checked = coerce(param, raw[param.name])
            if (checked is AppResult.Failure) return checked
            (checked as AppResult.Success).value?.let { values[param.name] = it }
        }
        return AppResult.Success(ValidatedArgs(values))
    }

    private fun coerce(param: ToolParam, value: Any?): AppResult<Any?> {
        if (value == null) return if (param.required) invalid(param, "is required") else AppResult.Success(null)
        return when (param) {
            is ToolParam.Text -> text(param, value)
            is ToolParam.Whole -> whole(param, value)
            is ToolParam.Flag -> flag(param, value)
            is ToolParam.Choice -> choice(param, value)
        }
    }

    private fun text(param: ToolParam.Text, value: Any): AppResult<Any?> = when {
        value !is String -> invalid(param, "must be text")
        value.length > param.maxLength -> invalid(param, "is longer than ${param.maxLength} characters")
        param.pattern != null && !param.pattern.matches(value) -> invalid(param, "has an invalid format")
        else -> AppResult.Success(value)
    }

    private fun whole(param: ToolParam.Whole, value: Any): AppResult<Any?> {
        val number = wholeNumberOf(value) ?: return invalid(param, "must be a whole number")
        val inRange = number in param.min..param.max
        val range = "${param.min} and ${param.max}"
        return if (inRange) AppResult.Success(number) else invalid(param, "must be between $range")
    }

    private fun flag(param: ToolParam.Flag, value: Any): AppResult<Any?> = when {
        value is Boolean -> AppResult.Success(value)
        value is String && value.lowercase() in BOOLEAN_WORDS -> AppResult.Success(value.lowercase().toBoolean())
        else -> invalid(param, "must be true or false")
    }

    private fun choice(param: ToolParam.Choice, value: Any): AppResult<Any?> {
        val match = (value as? String)?.trim()?.let { text -> param.values.firstOrNull { it.equals(text, true) } }
        return if (match != null) AppResult.Success(match) else invalid(param, "must be one of ${param.values}")
    }

    private fun wholeNumberOf(value: Any): Int? = when (value) {
        is Int -> value
        is Long -> value.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        is Double -> value.takeIf { it == Math.rint(it) && it.absoluteValue <= Int.MAX_VALUE }?.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    private fun invalid(param: ToolParam, problem: String) =
        failure(AppError.InvalidArgument("Argument '${param.name}' $problem"))
}
