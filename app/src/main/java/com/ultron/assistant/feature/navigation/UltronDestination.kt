package com.ultron.assistant.feature.navigation

sealed class UltronDestination(val route: String) {
    data object Chat : UltronDestination("chat")
    data object SuperIntelligence : UltronDestination("super_intelligence")
    data object Memory : UltronDestination("memory")
    data object Hermes : UltronDestination("hermes")
    data object Activity : UltronDestination("activity")
    data object Permissions : UltronDestination("permissions")
    data object DeveloperStudio : UltronDestination("developer_studio")
    data object Settings : UltronDestination("settings")
    data object Mcp : UltronDestination("mcp")
    data object Gallery : UltronDestination("gallery")
    data object Cron : UltronDestination("cron")
    data object LocalModels : UltronDestination("local_models")
    data object Walkthrough : UltronDestination("walkthrough")

    data object Diagnostics : UltronDestination("diagnostics/{conversationId}") {
        fun create(conversationId: String) = "diagnostics/$conversationId"
    }

    data object RunTimeline : UltronDestination("run/{runId}") {
        fun create(runId: String) = "run/$runId"
    }
}
