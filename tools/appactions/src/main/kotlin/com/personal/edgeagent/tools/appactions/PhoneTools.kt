package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.telecom.CallAssistant
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallPlacer
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.tools.ContactLookup
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolResultMapper
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ToolSummaryFormatter
import com.personal.edgeagent.tools.registry.ValidatedArgs

private const val MAX_TARGET = 100
private const val MAX_WORDS = 1_000

private val SAY_PARAMS = listOf(
    ToolParam.Text("script", "Name of a saved call script, such as Busy", required = false, maxLength = MAX_TARGET),
    ToolParam.Text("say", "Words to say instead of a saved script", required = false, maxLength = MAX_WORDS),
)

private fun phoneSpec(params: List<ToolParam>, risk: RiskLevel) = ToolSpec(
    parameters = params,
    baseRisk = risk,
    requiredCapabilities = emptySet(),
    timeout = STANDARD_TOOL_TIMEOUT,
    idempotent = false,
    sideEffect = SideEffect.COMMUNICATION,
)

private fun ValidatedArgs.sayRequest() = SayRequest(stringOrNull("script"), stringOrNull("say"))

private fun SayRequest.describe(): String = when {
    !scriptName.isNullOrBlank() -> " and read the $scriptName script"
    !text.isNullOrBlank() -> " and say ${ToolSummaryFormatter.quoted(text!!)}"
    else -> ""
}

private fun List<CallInfo>.ringing() = firstOrNull { it.state == CallState.RINGING }

private fun List<CallInfo>.inProgress() = firstOrNull { it.state == CallState.ACTIVE || it.state == CallState.HOLDING }

private fun <T> T?.orNoCall(what: String): AppResult<T> =
    if (this != null) AppResult.Success(this) else failure(AppError.Unavailable(what))

/** `phone.call`: places a call, optionally saying a script when it connects. Needs approval every time (ADR-056). */
class PhoneCallTool(
    private val placer: CallPlacer,
    private val contacts: ContactLookup,
    private val assistant: CallAssistant,
) : AgentTool {
    override val name = "phone.call"
    override val description =
        "Call a phone number or a contact. Optionally say a saved script or some words once connected."
    override val spec = phoneSpec(
        listOf(ToolParam.Text("number", "Phone number or contact name", maxLength = MAX_TARGET)) + SAY_PARAMS,
        RiskLevel.HIGH,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        val request = arguments.sayRequest()
        val result = numberFor(contacts, arguments.string("number")).andThen { number ->
            armThenPlace(number, request)
        }
        return ToolResultMapper.fromUnit(result)
    }

    // The assistant is armed first so a missing script stops the call before anything is dialled.
    private suspend fun armThenPlace(number: String, request: SayRequest): AppResult<Unit> {
        if (!request.isEmpty) {
            val armed = assistant.assist(null, request)
            if (armed is AppResult.Failure) return armed
        }
        val placed = placer.place(number)
        if (placed is AppResult.Failure) assistant.stop()
        return placed
    }

    override fun summarize(arguments: ValidatedArgs): String =
        "Call ${arguments.string("number")}${arguments.sayRequest().describe()}"
}

/** `phone.answer`: answers the ringing call, optionally saying a script or some words. */
class PhoneAnswerTool(
    private val controller: CallController,
    private val assistant: CallAssistant,
) : AgentTool {
    override val name = "phone.answer"
    override val description =
        "Answer the ringing call. Optionally say a saved script or some words, for example that you are busy."
    override val spec = phoneSpec(SAY_PARAMS, RiskLevel.MEDIUM)

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        val request = arguments.sayRequest()
        val result = controller.calls.value.ringing().orNoCall("Nothing is ringing").andThen { call ->
            controller.answer(call.id).andThen { sayOn(call.id, request) }
        }
        return ToolResultMapper.fromUnit(result)
    }

    private suspend fun sayOn(callId: String, request: SayRequest): AppResult<Unit> =
        if (request.isEmpty) AppResult.Success(Unit) else assistant.assist(callId, request)
}

/** `phone.end`: declines the ringing call, or hangs up the call in progress. */
class PhoneEndTool(private val controller: CallController, private val assistant: CallAssistant) : AgentTool {
    override val name = "phone.end"
    override val description = "Decline the ringing call or hang up the call in progress."
    override val spec = phoneSpec(emptyList(), RiskLevel.MEDIUM)

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        val calls = controller.calls.value
        assistant.stop()
        val result = calls.ringing()?.let { controller.reject(it.id) }
            ?: calls.inProgress()?.let { controller.hangUp(it.id) }
            ?: failure(AppError.Unavailable("There is no call to end"))
        return ToolResultMapper.fromUnit(result)
    }
}

/** `phone.script.read`: says a saved script or some words on the call in progress. */
class PhoneScriptReadTool(
    private val controller: CallController,
    private val assistant: CallAssistant,
) : AgentTool {
    override val name = "phone.script.read"
    override val description = "Read a saved script, or some words, aloud on the call in progress."
    override val spec = phoneSpec(SAY_PARAMS, RiskLevel.MEDIUM)

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        val request = arguments.sayRequest()
        val result = controller.calls.value.inProgress().orNoCall("There is no call in progress").andThen {
            assistant.assist(it.id, request.copy(endCallAfter = false))
        }
        return ToolResultMapper.fromUnit(result)
    }
}
