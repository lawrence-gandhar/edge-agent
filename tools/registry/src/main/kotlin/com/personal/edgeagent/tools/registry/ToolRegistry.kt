package com.personal.edgeagent.tools.registry

/** Every tool the app offers. Two tools with the same name are a programming error and stop the app at start-up. */
class ToolRegistry(tools: Collection<AgentTool>) {
    private val byName: Map<String, AgentTool>

    init {
        val duplicates = tools.groupBy { it.name }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "Duplicate tool names: ${duplicates.sorted()}" }
        byName = tools.associateBy { it.name }
    }

    fun find(name: String): AgentTool? = byName[name]

    fun all(): List<AgentTool> = byName.values.sortedBy { it.name }

    /** The tools one caller may use; used to tell a model which tools exist for it. */
    fun forAccess(access: ToolAccess): List<AgentTool> = all().filter { access.permits(it.name) }
}
