package com.personal.edgeagent.domain.tools

/** Gives an agent its own invoker that can reach only the tools it was granted (least privilege, one per run). */
fun interface ToolInvokerFactory {
    fun forAgent(taskId: String, agentId: String, allowedTools: Set<String>): ToolInvoker
}
