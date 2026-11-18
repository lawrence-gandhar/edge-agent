package com.personal.edgeagent.agents

/**
 * Small models often get the brackets of a JSON reply wrong: a missing `}` before a `]`, or a reply cut short. This
 * closes what is open, in the right order, and changes nothing else; the result is then checked as strictly as any
 * other plan (known agents, plain parameters, step limit), so a repaired reply is never trusted more than a clean one.
 */
internal object JsonRepair {
    fun balanced(text: String): String = Balancer().apply { text.forEach(::feed) }.finish()
}

private val CLOSERS = mapOf('{' to '}', '[' to ']')

private class Balancer {
    private val open = ArrayDeque<Char>()
    private val out = StringBuilder()
    private var inString = false
    private var escaped = false

    fun feed(char: Char) = if (inString) insideString(char) else outsideString(char)

    fun finish(): String {
        if (inString) out.append('"')
        while (open.isNotEmpty()) out.append(CLOSERS.getValue(open.removeLast()))
        return out.toString()
    }

    private fun insideString(char: Char) {
        out.append(char)
        escaped = !escaped && char == '\\'
        if (char == '"' && !escaped) inString = false
    }

    private fun outsideString(char: Char) {
        when {
            char == '"' -> { inString = true; out.append(char) }
            char in CLOSERS -> { open.addLast(char); out.append(char) }
            char == '}' || char == ']' -> closeUntil(char)
            else -> out.append(char)
        }
    }

    /** A closer that does not match the innermost open bracket first closes whatever was left open inside it. */
    private fun closeUntil(closer: Char) {
        if (open.none { CLOSERS.getValue(it) == closer }) return
        do {
            val expected = CLOSERS.getValue(open.removeLast())
            out.append(expected)
        } while (expected != closer)
    }
}
