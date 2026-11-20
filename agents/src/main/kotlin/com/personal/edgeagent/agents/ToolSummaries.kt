package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

private const val CLOCK_DIGITS = 2

/** One short sentence per tool result, fit for the screen. Pure, so it is tested without a device. */
object ToolSummaries {
    fun of(tool: String, arguments: JsonObject, data: JsonElement): String = when (tool) {
        "device.status" -> statusLine(data)
        "flashlight.toggle" -> "Flashlight turned ${if (arguments.text("enabled", "true") == "true") "on" else "off"}"
        "volume.set" -> "Volume for ${arguments.text("stream", "music")} set to ${arguments.text("percent", "?")}%"
        "brightness.set" -> "Brightness set to ${arguments.text("percent", "?")}%"
        "camera.open" -> "Camera opened: tap the shutter to take the picture"
        "settings.open" -> "Opened the ${arguments.text("panel", "settings")} settings page"
        "app.open" -> "Opened ${arguments.text("name", "the app")}"
        "alarm.set" -> "Alarm set for ${arguments.text("hour", "?")}:${clockMinutes(arguments)}"
        "sms.draft" -> "Prepared a text message draft for ${arguments.text("phoneNumber", "the contact")}"
        else -> searchOrPhoneLine(tool, arguments) ?: "Ran $tool"
    }

    private fun searchOrPhoneLine(tool: String, arguments: JsonObject): String? = when (tool) {
        "web.search" -> "Started a search for \"${arguments.text("query", "")}\""
        "youtube.search" -> "Opened YouTube Music on \"${arguments.text("query", "")}\""
        "phone.call" -> "Calling ${arguments.text("number", "the contact")}"
        "phone.answer" -> "Answered the call"
        "phone.end" -> "Call ended"
        "phone.script.read" -> "Reading the script on the call"
        else -> null
    }

    private fun clockMinutes(arguments: JsonObject): String = arguments.text("minute", "0").padStart(CLOCK_DIGITS, '0')

    private fun statusLine(data: JsonElement): String {
        val status = data as? JsonObject ?: JsonObject(emptyMap())
        val network = status["network"]?.jsonPrimitive?.content?.let { "network $it" }
        val parts = listOfNotNull(batteryPart(status), network)
        if (parts.isEmpty()) return "Device status read"
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    private fun batteryPart(status: JsonObject): String? {
        val battery = status["battery"] as? JsonObject
        val percent = battery?.get("percent")?.jsonPrimitive?.intOrNull ?: return null
        val charging = battery["charging"]?.jsonPrimitive?.booleanOrNull == true
        return "battery $percent%${if (charging) " (charging)" else ""}"
    }
}
