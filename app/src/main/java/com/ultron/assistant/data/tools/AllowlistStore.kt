package com.ultron.assistant.data.tools

import com.ultron.assistant.core.settings.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Host allowlist for http.fetch_allowlisted. Empty by default: Ultron fetches
 * nothing until the user adds a host in Settings. A suffix match on the
 * registered host lets "example.com" cover "docs.example.com" without allowing
 * "notexample.com".
 */
@Singleton
class AllowlistStore @Inject constructor(
    private val settings: SettingsRepository
) {
    suspend fun isAllowed(host: String): Boolean {
        val lower = host.lowercase()
        return settings.current().fetchAllowlist.any { allowed ->
            val a = allowed.lowercase()
            lower == a || lower.endsWith(".$a")
        }
    }
}
