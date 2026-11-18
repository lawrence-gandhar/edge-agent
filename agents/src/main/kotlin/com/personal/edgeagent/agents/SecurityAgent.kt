package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.textOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val LONG_TEXT = 280

/** Plain checks on a piece of text. Notes only: nothing here can allow or block anything. */
object RiskNotes {
    private val link = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val code = Regex("""\b\d{4,8}\b""")
    private val secret = Regex("""\b(password|passcode|otp|pin|cvv|verification code)\b""", RegexOption.IGNORE_CASE)
    private val money = Regex("""\b(pay|payment|transfer|send money|bank|wire|invoice)\b""", RegexOption.IGNORE_CASE)

    fun of(text: String): List<String> = buildList {
        if (link.containsMatchIn(text)) add("The text contains a link.")
        if (secret.containsMatchIn(text) || code.containsMatchIn(text)) add("The text may contain a code or a secret.")
        if (money.containsMatchIn(text)) add("The text mentions money. Agents never make payments for you.")
        if (text.length > LONG_TEXT) add("The text is long for a quick reply.")
    }
}

/**
 * Advisory only. It has no tools, no model and no access to the policy engine (Konsist keeps :agents away from
 * `core.security`), so the most it can do is add notes next to an approval. The policy decides.
 */
class SecurityAgent(kit: SpecialistKit) : Specialist(kit, AgentDescriptors.security) {
    override suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome {
        val draft = input.params.textOrNull("text") ?: draftFrom(input.upstream.values)
            ?: return AgentOutcome.Failure("There is no text to look at", retryable = false)
        val notes = RiskNotes.of(draft)
        return AgentOutcome.Success(
            buildJsonObject {
                put("advisoryOnly", true)
                put("notes", JsonArray(notes.map(::JsonPrimitive)))
                put("summary", if (notes.isEmpty()) "No concerns noticed in the draft." else notes.joinToString(" "))
            },
        )
    }

    private fun draftFrom(outputs: Collection<JsonObject>): String? =
        outputs.firstNotNullOfOrNull { it.textOrNull("draft") }
}
