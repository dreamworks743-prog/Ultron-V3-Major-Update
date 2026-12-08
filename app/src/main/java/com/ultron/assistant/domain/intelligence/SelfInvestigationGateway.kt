package com.ultron.assistant.domain.intelligence

/**
 * Clean domain boundary for on-demand internal self-investigation so RunExecutor
 * never pulls heavy Android data-layer dependencies into pure unit tests.
 */
interface SelfInvestigationGateway {
    suspend fun investigateForChat(focusQuery: String): String
}
