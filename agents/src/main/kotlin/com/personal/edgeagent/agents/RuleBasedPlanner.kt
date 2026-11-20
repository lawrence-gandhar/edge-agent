package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One request pattern and the nodes it produces. [request] is the original text, [lower] the lower-cased copy. */
internal fun interface PlanTemplate {
    fun nodes(request: String, lower: String, builder: PlanBuilder): List<PlanNode>
}

private fun params(vararg pairs: Pair<String, Any>): JsonObject = JsonObject(
    pairs.associate { (name, value) ->
        name to when (value) {
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> JsonPrimitive(value.toString())
        }
    },
)

private fun String.hasAny(vararg words: String): Boolean = words.any { it in this }

private val STATUS_WORDS = arrayOf("phone status", "device status", "battery", "status of my phone", "check my phone")
private val SUMMARY_WORDS = arrayOf("summar", "digest", "overview", "catch me up", "prepare")
private val OFF_WORDS = arrayOf(" off", "disable", "stop")
private val QUOTED = Regex("""["“]([^"”]{1,300})["”]""")
private val SAYING = Regex("""\b(?:saying|says?|asks?|asking)\s+(.{1,300})$""", RegexOption.IGNORE_CASE)
private val VOLUME = Regex("""volume\D{0,24}?(\d{1,3})""")
private val BRIGHTNESS = Regex("""brightness\D{0,24}?(\d{1,3})""")
private val CAMERA = Regex(
    """\b(?:take|capture|snap|click)\b.{0,20}\b(?:picture|photo|pic|selfie)\b""" +
        """|\b(?:open|start|launch)\b.{0,12}\bcamera\b""",
)
private val YOUTUBE_SONG = Regex(
    """\b(?:play|listen to|watch)\s+(.{1,100}?)\s+(?:on|in|from)\s+(?:the\s+)?youtube\b""" +
        """|\byoutube\b.{0,12}?\b(?:play|search(?:\s+for)?)\s+(.{1,100})$""",
    RegexOption.IGNORE_CASE,
)
// The top result's button reads "Play <title>"; the mini player's reads "Play video" and is skipped (see below).
private const val YOUTUBE_PLAY_BUTTON = "Play"
private val MESSAGE = Regex(
    """\b(?:send|write|text|message|sms)\b.{0,30}?(\+?\d[\d -]{5,14}\d)\b""",
    RegexOption.IGNORE_CASE,
)
// One or more names ("Ankur, Saurabh and Harish"), then "saying", "say", "ask", "that" or a colon before the words.
private val MESSAGE_TO_NAME = Regex(
    """\b(?:send|write|text|message|sms)\b.{0,20}?\bto\s+""" +
        """([A-Za-z][A-Za-z .,&'-]{0,80}?)(?:\s+(?:and\s+)?(?:saying|says?|asks?|asking|that)\b|\s*::?)""",
    RegexOption.IGNORE_CASE,
)
private val NAME_SPLIT = Regex("""\s*(?:,|&|\band\b)\s*""", RegexOption.IGNORE_CASE)
private val ALARM =Regex("""alarm\D{0,24}?(\d{1,2}):(\d{2})""")
private val OPEN_APP = Regex("""^\s*open\s+(?!settings|(?:the\s+)?camera)(.{1,60}?)\s*$""", RegexOption.IGNORE_CASE)
private val RUN_WORKFLOW = Regex(
    """^\s*(?:run|start)\s+(?:the\s+|my\s+)?(.{1,60}?)\s+workflow\s*$|^\s*(?:run|start)\s+workflow\s+(.{1,60}?)\s*$""",
    RegexOption.IGNORE_CASE,
)
private val SEARCH = Regex("""search\s+(?:the\s+web\s+)?for\s+(.{1,100})""", RegexOption.IGNORE_CASE)

private val templates: List<PlanTemplate> = listOf(
    PlanTemplate { _, lower, b ->
        if (!lower.hasAny(*STATUS_WORDS)) return@PlanTemplate emptyList()
        listOf(b.node("status", AgentDescriptors.device, params("action" to "status")))
    },
    PlanTemplate { _, lower, b ->
        val wants = lower.contains("notification") && lower.hasAny(*SUMMARY_WORDS) && !lower.contains("reply")
        if (!wants) return@PlanTemplate emptyList()
        listOf(b.node("notifications", AgentDescriptors.notifications, params("mode" to "summarize")))
    },
    PlanTemplate { request, lower, b -> replyNodes(request, lower, b) },
    PlanTemplate { _, lower, b ->
        if (!lower.hasAny("flashlight", "torch")) return@PlanTemplate emptyList()
        val on = !lower.hasAny(*OFF_WORDS)
        listOf(b.node("flashlight", AgentDescriptors.device, params("action" to "flashlight", "enabled" to on)))
    },
    PlanTemplate { _, lower, b ->
        val percent = VOLUME.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }
            ?: return@PlanTemplate emptyList()
        val stream = if (lower.contains("ring")) "ring" else if (lower.contains("alarm")) "alarm" else "music"
        val arguments = params("action" to "volume", "stream" to stream, "percent" to percent)
        listOf(b.node("volume", AgentDescriptors.device, arguments))
    },
    PlanTemplate { _, lower, b ->
        val percent = BRIGHTNESS.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }
            ?: return@PlanTemplate emptyList()
        listOf(b.node("brightness", AgentDescriptors.device, params("action" to "brightness", "percent" to percent)))
    },
    PlanTemplate { _, lower, b ->
        if (!CAMERA.containsMatchIn(lower)) return@PlanTemplate emptyList()
        listOf(b.node("camera", AgentDescriptors.apps, params("action" to "camera")))
    },
    PlanTemplate { _, lower, b ->
        val match = ALARM.find(lower) ?: return@PlanTemplate emptyList()
        val hour = match.groupValues[1].toInt().takeIf { it in 0..23 } ?: return@PlanTemplate emptyList()
        val minute = match.groupValues[2].toInt().takeIf { it in 0..59 } ?: return@PlanTemplate emptyList()
        listOf(b.node("alarm", AgentDescriptors.apps, params("action" to "alarm", "hour" to hour, "minute" to minute)))
    },
    PlanTemplate { request, _, b -> youtubeNodes(request, b) },
    PlanTemplate { request, _, b -> phoneNodes(request, b) },
    PlanTemplate { request, _, b -> messageNodes(request, b) },
    PlanTemplate { request, _, b ->
        val name = OPEN_APP.find(request)?.groupValues?.get(1) ?: return@PlanTemplate emptyList()
        listOf(b.node("open", AgentDescriptors.apps, params("action" to "open", "name" to name)))
    },
    PlanTemplate { request, _, b ->
        val match = RUN_WORKFLOW.find(request) ?: return@PlanTemplate emptyList()
        val name = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: return@PlanTemplate emptyList()
        listOf(b.node("workflow", AgentDescriptors.workflow, params("workflow" to name)))
    },
    PlanTemplate { request, _, b ->
        val query = SEARCH.find(request)?.groupValues?.get(1)?.trim() ?: return@PlanTemplate emptyList()
        listOf(b.node("search", AgentDescriptors.apps, params("action" to "web", "query" to query)))
    },
)

/** Open YouTube Music on the song, then press its Play button: two steps in a chain. */
private fun youtubeNodes(request: String, builder: PlanBuilder): List<PlanNode> {
    val song = YOUTUBE_SONG.find(request)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
        ?: return emptyList()
    val open = builder.node("youtube", AgentDescriptors.apps, params("action" to "youtube", "query" to song))
    val play = builder.node(
        "play", AgentDescriptors.automation,
        params("click" to YOUTUBE_PLAY_BUTTON, "first" to true, "avoid" to "Play video", "wholeWord" to true),
        setOf("youtube"),
    )
    return listOf(open, play)
}

/**
 * Open the text (to a number or contact names) with the words given, then tap Send: one chain per recipient. The
 * chains run one after another, not together: every draft opens in the same Messages screen and the Send tap acts on
 * whatever is in front, so parallel chains would overwrite each other's draft. A chain that fails (an unclear contact
 * name) does not stop the ones after it.
 */
private fun messageNodes(request: String, builder: PlanBuilder): List<PlanNode> {
    val recipients = MESSAGE.find(request)?.groupValues?.get(1)?.trim()?.let(::listOf)
        ?: MESSAGE_TO_NAME.find(request)?.groupValues?.get(1)?.split(NAME_SPLIT)?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
    val text = QUOTED.find(request)?.groupValues?.get(1) ?: SAYING.find(request)?.groupValues?.get(1)?.trim()
    if (recipients.isNullOrEmpty() || text == null) return emptyList()
    return recipients.flatMapIndexed { index, who -> messageChain(index, who, text, builder) }
}

/** Draft then Send for one recipient; the first keeps the ids `message` and `send`, later ones add their number. */
private fun messageChain(index: Int, recipient: String, text: String, builder: PlanBuilder): List<PlanNode> {
    val suffix = if (index == 0) "" else (index + 1).toString()
    val previousSend = if (index <= 1) "send" else "send$index"
    val draft = builder.node(
        "message$suffix", AgentDescriptors.apps,
        params("action" to "sms", "phoneNumber" to recipient, "message" to text),
        waitsForPerson = true,
        // A failed turn does not cancel the next one; sms.draft can wait for the owner's approval.
        runsAfter = if (index == 0) emptySet() else setOf(previousSend),
    )
    val send = builder.node(
        "send$suffix", AgentDescriptors.automation, params("click" to "Send", "first" to true), setOf("message$suffix"),
        waitsForPerson = true,
    )
    return listOf(draft, send)
}

/** Draft a reply, add advisory notes, then send it after approval: three steps in a chain. */
private fun replyNodes(request: String, lower: String, builder: PlanBuilder): List<PlanNode> {
    if (!lower.contains("reply") || !lower.hasAny("notification", "message")) return emptyList()
    val literal = QUOTED.find(request)?.groupValues?.get(1) ?: SAYING.find(request)?.groupValues?.get(1)?.trim()
    val sendParams = literal?.let { params("mode" to "send", "replyText" to it) } ?: params("mode" to "send")
    val draftParams = literal?.let { params("mode" to "draft", "replyText" to it) } ?: params("mode" to "draft")
    val draft = builder.node("draft", AgentDescriptors.notifications, draftParams)
    val advice = builder.node("advice", AgentDescriptors.security, JsonObject(emptyMap()), setOf("draft"))
    val send = builder.node(
        "send", AgentDescriptors.notifications, sendParams, setOf("draft", "advice"), waitsForPerson = true,
    )
    return listOf(draft, advice, send)
}

/**
 * Fixed templates for the requests people make most. Rule 26 of the project: the deterministic path comes first, so a
 * common request costs no model call and always gives the same plan. Independent templates that match together become
 * parallel steps (they share no edges); a reply is a chain.
 */
class RuleBasedPlanner(private val builder: PlanBuilder) : TaskPlanner {
    override suspend fun plan(request: String, agents: List<AgentSetting>): PlanOutcome {
        val lower = request.lowercase()
        val nodes = templates.flatMap { it.nodes(request, lower, builder) }
        return if (nodes.isEmpty()) {
            PlanOutcome.NotUnderstood("No template matches this request")
        } else {
            PlanOutcome.Planned(builder.plan(nodes), PlanSource.RULE)
        }
    }
}
