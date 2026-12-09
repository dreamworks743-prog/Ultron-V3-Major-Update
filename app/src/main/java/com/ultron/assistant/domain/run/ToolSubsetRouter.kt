package com.ultron.assistant.domain.run

import com.ultron.assistant.domain.tools.ToolManifest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-stage dynamic tool router.
 *
 * Sending every registered tool schema on every turn costs 3.5k–5k input
 * tokens and makes small local models hallucinate wrong calls. This router
 * classifies the turn on-device in under 2 ms and returns only the compact
 * domain packs that can possibly answer it. The hard cap is 12 tools per call.
 *
 * A pack is only added when its vocabulary appears in the request. The core
 * five are always present. The developer self-audit pack is only added when the
 * user explicitly asks about Ultron's own source, bugs, architecture, or tests.
 */
@Singleton
class ToolSubsetRouter @Inject constructor() {

    enum class Pack(val label: String, val toolIds: List<String>) {
        CORE(
            "Always-on core",
            listOf("time.now", "memory.search", "memory.save", "web.search_duckduckgo", "device.status")
        ),
        PHONE(
            "Phone & comms",
            listOf(
                "contacts.search", "phone.call", "comms.send_message", "calendar.manage",
                "device.control", "notifications.read_reply", "navigation.maps", "apps.launch",
                "clock.timer", "clock.alarm", "device.flashlight", "device.settings",
                "clipboard.read", "clipboard.write", "calc.eval", "apps.list"
            )
        ),
        SCREEN(
            "Screen operator",
            listOf("screen.observe", "screen.act", "macro.run", "macro.record", "apps.launch")
        ),
        FILES(
            "Files & docs",
            listOf(
                "storage.list_files", "storage.read_file", "storage.write_file",
                "storage.create_folder", "storage.move_file", "storage.batch_move_files",
                "storage.search_files", "storage.organize_directory", "storage.delete_file",
                "document.extract_text", "conversation.search", "reminder.create_draft"
            )
        ),
        AUTOMATION(
            "Automation & media",
            listOf(
                "cron.create_task", "cron.list_tasks", "cron.delete_task",
                "gallery.generate_image", "web.search_open", "url.open", "http.fetch_allowlisted",
                "hermes.learn_user_preference", "hermes.remember_fact", "hermes.update_agent_soul",
                "memory.forget"
            )
        ),
        DEVELOPER(
            "Developer self-audit",
            listOf(
                "system.readiness_check", "system.read_source", "system.read_source_full",
                "system.grep_source", "system.scan_bugs", "system.run_self_tests",
                "system.propose_fix", "system.verify_source_integrity", "system.capability_audit",
                "system.architecture_lookup", "system.failure_investigate",
                "system.improvement_review", "system.improvement_propose"
            )
        )
    }

    data class Selection(
        val packs: List<Pack>,
        val toolIds: Set<String>,
        val reason: String
    )

    fun select(rawQuery: String): Selection {
        val query = rawQuery.lowercase(Locale.getDefault())
        val selected = mutableListOf(Pack.CORE)
        val reasons = mutableListOf<String>()

        fun add(pack: Pack, hit: String) {
            if (pack !in selected) {
                selected += pack
                reasons += hit
            }
        }

        if (DEVELOPER_WORDS.any { query.contains(it) }) add(Pack.DEVELOPER, "developer")
        if (SCREEN_WORDS.any { query.contains(it) }) add(Pack.SCREEN, "screen")
        if (PHONE_WORDS.any { query.contains(it) }) add(Pack.PHONE, "phone")
        if (FILES_WORDS.any { query.contains(it) }) add(Pack.FILES, "files")
        if (AUTOMATION_WORDS.any { query.contains(it) }) add(Pack.AUTOMATION, "automation")

        // A developer audit needs the whole self-inspection pack, so it wins
        // the budget. Every other turn shares the budget fairly: packs take
        // turns, so a second pack is never starved by the first.
        val ordered = if (Pack.DEVELOPER in selected) {
            listOf(Pack.DEVELOPER) + selected.filter { it != Pack.DEVELOPER }
        } else {
            selected
        }

        val ids = linkedSetOf<String>()
        if (Pack.DEVELOPER in selected) {
            (Pack.DEVELOPER.toolIds + Pack.CORE.toolIds).forEach { id ->
                if (ids.size < MAX_TOOLS) ids += id
            }
        } else {
            val queues = ordered.map { ArrayDeque(it.toolIds) }
            while (ids.size < MAX_TOOLS && queues.any { it.isNotEmpty() }) {
                for (queue in queues) {
                    if (ids.size >= MAX_TOOLS) break
                    queue.removeFirstOrNull()?.let { ids += it }
                }
            }
        }
        return Selection(
            packs = ordered,
            toolIds = ids,
            reason = if (reasons.isEmpty()) "core only" else reasons.joinToString("+")
        )
    }

    /**
     * Filters registered manifests down to the selected packs. Dynamic MCP
     * tools are included only when the automation pack is active, because a
     * random MCP tool is almost never relevant to "what's the weather".
     */
    fun filter(offered: List<ToolManifest>, rawQuery: String): List<ToolManifest> {
        val selection = select(rawQuery)
        val result = mutableListOf<ToolManifest>()
        for (manifest in offered) {
            if (result.size >= MAX_TOOLS) break
            val id = manifest.id
            val included = when {
                id.startsWith("mcp.") -> Pack.AUTOMATION in selection.packs
                id.startsWith("system.") -> Pack.DEVELOPER in selection.packs
                else -> id in selection.toolIds
            }
            if (included) result += manifest
        }
        return result
    }

    /** Static text injected in the frozen system prefix. Never changes per turn. */
    fun staticPackDescription(): String = buildString {
        append("\n\n[Tool routing]")
        append("\nUltron exposes compact tool packs, not every tool on every turn. ")
        append("Packs available: ")
        append(Pack.entries.joinToString("; ") { "${it.label}: ${it.toolIds.take(4).joinToString(", ")}…" })
        append(". If a task needs a tool that is not offered, say which pack you need instead of pretending.")
    }

    private companion object {
        const val MAX_TOOLS = 12

        val DEVELOPER_WORDS = listOf(
            "ultron source", "your source", "your code", "source code", "self test", "self-test",
            "scan bug", "scan the bug", "architecture", "capability audit", "readiness",
            "verify source", "propose fix", "improvement review", "dev studio", "developer studio",
            "codebase", "kotlin file", "stack trace", "apk build"
        )
        val SCREEN_WORDS = listOf(
            "screen", "on screen", "tap ", "click ", "scroll", "swipe", "ui tree", "screen dekho",
            "meri screen", "see my screen", "type into", "fill the form", "open and", "on the app",
            "book a cab", "order food", "macro", "record my steps"
        )
        val PHONE_WORDS = listOf(
            "call ", "dial", "phone", "sms", "text ", "message", "whatsapp", "telegram", "contact",
            "alarm", "timer", "remind", "volume", "brightness", "torch", "flashlight", "music",
            "media", "play ", "pause", "next song", "dnd", "do not disturb", "silent", "calendar",
            "meeting", "schedule", "event", "notification", "reply", "navigate", "directions",
            "nearby", "email", "mail ", "ghanti", "awaz", "baje", "laga", "kholo", "chalu", "band"
        )
        val FILES_WORDS = listOf(
            "file", "folder", "pdf", "document", "storage", "download", "organize", "rename",
            "move file", "search file", "read file", "write file", "delete file", "extract text",
            "attachment", "docx", "spreadsheet", "csv"
        )
        val AUTOMATION_WORDS = listOf(
            "schedule", "every day", "every morning", "daily", "cron", "recurring", "automat",
            "image", "picture", "draw", "generate", "mcp", "server tool", "remember", "forget",
            "memory", "persona", "soul", "preference", "fetch url", "open url", "web search"
        )
    }
}
