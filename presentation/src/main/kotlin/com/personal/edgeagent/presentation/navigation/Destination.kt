package com.personal.edgeagent.presentation.navigation

/**
 * Every screen from the spec (section 19). All of them are implemented; [AppNavHost] gives each one its route.
 */
enum class Destination(
    val route: String,
    val title: String,
    val summary: String,
    /** False for developer screens that are not one of the spec's screens. */
    val inSpec: Boolean = true,
) {
    Dashboard("dashboard", "Dashboard", "Supervisor, agents, models, battery and local-only status"),
    Agents("agents", "Agent Management", "Enable agents, prompts, tools, permissions and concurrency"),
    Monitor("monitor", "Execution Monitor", "Parallel agents, chains, DAG, queue and failures"),
    Memory("memory", "Shared Memory", "Memory tiers, sizes, retention and deletion"),
    Models("models", "Model Management", "Installed models, capabilities and runtime status"),
    Permissions("permissions", "Permissions", "Accessibility, notification access and runtime permissions"),
    Approvals("approvals", "Approval Centre", "Pending requests, approval history and the audit log"),
    Workflows("workflows", "Workflow Manager", "Create, edit and run workflows"),
    ToolTesting("tool-testing", "Tool Testing", "Manual tests for the four native Android modules"),
    Logs("logs", "Logs and Observability", "Agent, workflow and tool execution logs"),
    Privacy("privacy", "Privacy Dashboard", "Network policy, stored data, retention and encryption"),
    Settings("settings", "Settings", "Network policy and execution limits"),
    StateLab("state-lab", "State Lab", "Developer: simulated agents sharing persisted state", inSpec = false),
    EngineDemo("engine-demo", "Engine Demo", "Developer: scenarios A to E with scripted agents", inSpec = false),
    CallAssistant("call-assistant", "Call assistant", "Phone app, call scripts and call transcripts", inSpec = false),
    VoiceModels("voice-models", "Voice Models", "Import, verify and delete on-device speech models", inSpec = false),
    ;

    companion object {
        val start = Dashboard
        val reachableFromDashboard: List<Destination> = entries.filter { it != Dashboard }
    }
}
