package com.personal.edgeagent.ai.koog

import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.utils.time.KoogClock
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import kotlinx.serialization.json.JsonObject

/** Koog's typed messages on one side, the runtime's plain chat turns on the other. Pure conversions. */
internal object KoogMessages {
    private fun meta() = ResponseMetaInfo.create(KoogClock.System)

    fun reply(text: String) = Message.Assistant(MessagePart.Text(text), meta())

    fun call(name: String, arguments: JsonObject) =
        Message.Assistant(MessagePart.Tool.Call(id = name, tool = name, args = arguments), meta())

    /** Koog keeps the conversation as typed parts; the model only sees text, so each part becomes one turn. */
    fun turnsOf(message: Message): List<ChatTurn> = when (message) {
        is Message.System -> emptyList()
        is Message.User -> message.parts.mapNotNull(::requestTurn)
        is Message.Assistant -> message.parts.mapNotNull(::responseTurn)
    }

    private fun requestTurn(part: MessagePart.RequestPart): ChatTurn? = when (part) {
        is MessagePart.Text -> ChatTurn(ChatRole.USER, part.text)
        is MessagePart.Tool.Result -> ChatTurn(ChatRole.TOOL, "Tool ${part.tool} result: ${part.output}")
        else -> null
    }

    private fun responseTurn(part: MessagePart.ResponsePart): ChatTurn? = when (part) {
        is MessagePart.Text -> ChatTurn(ChatRole.MODEL, part.text)
        is MessagePart.Tool.Call ->
            ChatTurn(ChatRole.MODEL, """{"tool_call": {"name": "${part.tool}", "arguments": ${part.args}}}""")
        else -> null
    }
}
