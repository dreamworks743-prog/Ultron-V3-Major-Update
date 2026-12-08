package com.ultron.assistant.domain.fastpath

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.tools.CalculatorEngine
import com.ultron.assistant.domain.tools.DeviceGateway
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class FastCommandReply(
    val actionId: String,
    val responseText: String,
    val spokenText: String = responseText,
    val succeeded: Boolean = true
)

/**
 * Zero-LLM local fast-reply router (inspired by Android Jarvis voice utilities).
 *
 * Executes unambiguous device commands, utilities, timers, app launches, math,
 * and personal memory actions in <5ms on-device without waiting for remote inference.
 */
@Singleton
class JarvisFastCommandRouter @Inject constructor(
    private val device: DeviceGateway,
    private val memories: UserMemoryRepository,
    private val clock: UltronClock
) {

    suspend fun tryHandle(rawInput: String): FastCommandReply? {
        val raw = rawInput.trim()
        if (raw.isBlank()) return null
        val lower = raw.lowercase(Locale.getDefault())

        // 1. Explicit slash commands
        if (raw.startsWith("/")) {
            return handleSlashCommand(raw, lower)
        }

        // 2. Strict natural-language shortcuts (never capture open-ended AI questions)
        if (!raw.contains('?')) {
            when {
                isTimeQuery(lower) -> return currentTimeReply()
                isBatteryOrDeviceQuery(lower) -> return deviceStatusReply()
                lower == "list apps" || lower == "show installed apps" -> return listAppsReply()
                lower == "read clipboard" || lower == "what is in my clipboard" -> return readClipboardReply()
                lower == "turn on flashlight" || lower == "turn on the flashlight" ||
                    lower == "turn on torch" || lower == "flashlight on" || lower == "torch on" ->
                    return flashlightReply(true)
                lower == "turn off flashlight" || lower == "turn off the flashlight" ||
                    lower == "turn off torch" || lower == "flashlight off" || lower == "torch off" ->
                    return flashlightReply(false)
                lower == "what do you remember about me" || lower == "show my memory" || lower == "show my memories" ->
                    return listMemoriesReply()
            }

            // "remember that my ..." or "remember I ..."
            REMEMBER_NATURAL.matchEntire(raw)?.let { m ->
                return rememberReply(m.groupValues[1])
            }

            // "forget about <topic>"
            FORGET_NATURAL.matchEntire(raw)?.let { m ->
                return forgetReply(m.groupValues[1])
            }

            // "set a timer for 5 minutes" / "set timer for 30 seconds"
            TIMER_NATURAL.find(lower)?.let {
                val secs = parseDurationSeconds(lower)
                if (secs != null && secs > 0) return setTimerReply(secs)
            }

            // "set alarm for 7:30 am"
            ALARM_NATURAL.find(lower)?.let {
                val parsed = parseAlarmTime(lower)
                if (parsed != null) return setAlarmReply(parsed.first, parsed.second)
            }

            // "open youtube" / "launch whatsapp" (strictly short 1-3 word target)
            OPEN_APP_NATURAL.matchEntire(raw)?.let { m ->
                val target = m.groupValues[1].trim()
                if (isSafeShortAppTarget(target)) {
                    val targetLower = target.lowercase(Locale.getDefault())
                    if (targetLower == "settings" || targetLower.endsWith(" settings")) {
                        val section = targetLower.removeSuffix("settings").trim().ifBlank { null }
                        return openSettingsReply(section)
                    }
                    return openAppReply(target)
                }
            }

            // "calculate 25 * 40" / "compute 15% of 200"
            CALC_NATURAL.matchEntire(raw)?.let { m ->
                return calcReply(m.groupValues[1])
            }
        } else {
            // Allow direct "what time is it?" / "what's my battery?"
            val normalizedNoMark = lower.removeSuffix("?").trim()
            if (isTimeQuery(normalizedNoMark)) return currentTimeReply()
            if (isBatteryOrDeviceQuery(normalizedNoMark)) return deviceStatusReply()
            if (normalizedNoMark == "what do you remember about me") return listMemoriesReply()
        }

        return null
    }

    private suspend fun handleSlashCommand(raw: String, lower: String): FastCommandReply {
        val parts = raw.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase(Locale.getDefault())
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        return when (cmd) {
            "/help" -> FastCommandReply(
                actionId = "help",
                responseText = HELP_TEXT,
                spokenText = "${UltronEmoji.HELP} You can use commands like open app, set timer, set alarm, check battery, calculate math, toggle flashlight, or tell me what to remember."
            )
            "/time", "/date" -> currentTimeReply()
            "/device", "/battery", "/status" -> deviceStatusReply()
            "/apps" -> listAppsReply()
            "/open" -> if (arg.isBlank()) usage("Use `/open YouTube` or `/open WhatsApp`.") else openAppReply(arg)
            "/search" -> if (arg.isBlank()) usage("Use `/search <query>`.") else openWebSearchReply(arg)
            "/url" -> if (arg.isBlank()) usage("Use `/url example.com`.") else openUrlReply(arg)
            "/timer" -> {
                val secs = parseDurationSeconds(arg)
                if (secs == null || secs <= 0) usage("Use `/timer 5m`, `/timer 90s`, or `/timer 1h 15m`.")
                else setTimerReply(secs)
            }
            "/alarm" -> {
                val hm = parseAlarmTime(arg)
                if (hm == null) usage("Use `/alarm 07:30` or `/alarm 7:30 pm`.")
                else setAlarmReply(hm.first, hm.second)
            }
            "/calc" -> if (arg.isBlank()) usage("Use `/calc 18 * 24` or `/calc 15% of 200`.") else calcReply(arg)
            "/clip", "/clipboard" -> readClipboardReply()
            "/copy" -> if (arg.isBlank()) usage("Use `/copy <text>`.") else copyClipboardReply(arg)
            "/torch", "/flashlight" -> when (arg.lowercase(Locale.getDefault())) {
                "on", "true", "1" -> flashlightReply(true)
                "off", "false", "0" -> flashlightReply(false)
                else -> usage("Use `/torch on` or `/torch off`.")
            }
            "/settings" -> openSettingsReply(arg.ifBlank { null })
            "/remember" -> if (arg.isBlank()) usage("Use `/remember My favorite language is Kotlin`.") else rememberReply(arg)
            "/rule" -> if (arg.isBlank()) usage("Use `/rule Always include acceptance tests in briefs`.") else rememberRuleReply(arg)
            "/project" -> if (arg.isBlank()) usage("Use `/project Target Android 15 Jetpack Compose`.") else rememberProjectReply(arg)
            "/memory", "/memories" -> listMemoriesReply()
            "/forget" -> if (arg.isBlank()) usage("Use `/forget <keyword>`.") else forgetReply(arg)
            else -> FastCommandReply(
                actionId = "unknown_command",
                responseText = "${UltronEmoji.WARNING} Unknown command `$cmd`. Type `/help` to see all instant Jarvis commands.",
                spokenText = "${UltronEmoji.WARNING} Unknown command. Say help to hear available commands.",
                succeeded = false
            )
        }
    }

    private fun currentTimeReply(): FastCommandReply {
        val now = clock.nowMillis()
        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val pretty = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy 'at' h:mm a", Locale.getDefault()).format(zdt)
        return FastCommandReply(
            actionId = "time.now",
            responseText = "${UltronEmoji.CLOCK} It's $pretty (${zone.id}).",
            spokenText = "It's $pretty."
        )
    }

    private suspend fun deviceStatusReply(): FastCommandReply {
        val s = device.status()
        val batteryText = if (s.batteryPercent >= 0) {
            "${s.batteryPercent}%${if (s.charging) " (charging)" else ""}"
        } else {
            "Unavailable"
        }
        val text = buildString {
            appendLine("${UltronEmoji.DEVICE} **Device Status**")
            appendLine("• ${UltronEmoji.BATTERY} Battery: $batteryText")
            appendLine("• Device: ${s.deviceModel} (Android ${s.androidVersion}, API ${s.sdkInt})")
            appendLine("• Network: ${s.networkTransport}")
            append("• ${UltronEmoji.MEMORY} App memory: ${s.appUsedRamMb} MB / ${s.appMaxRamMb} MB")
        }
        val spoken = "Battery is at $batteryText on ${s.networkTransport}."
        return FastCommandReply(actionId = "device.status", responseText = text, spokenText = spoken)
    }

    private suspend fun listAppsReply(): FastCommandReply {
        val apps = device.listApps(30)
        if (apps.isEmpty()) {
            return FastCommandReply("apps.list", "No launchable apps were found on this device.", succeeded = false)
        }
        val text = buildString {
            appendLine("${UltronEmoji.APPS} **Installed apps (showing ${apps.size}):**")
            apps.forEach { appendLine("• ${it.label} (`${it.packageName}`)") }
        }.trim()
        return FastCommandReply(
            actionId = "apps.list",
            responseText = text,
            spokenText = "Found ${apps.size} apps, starting with ${apps.take(5).joinToString { it.label }}."
        )
    }

    private suspend fun openAppReply(target: String): FastCommandReply {
        val res = device.launchApp(target)
        val msg = listOfNotNull(res.message, res.detail?.takeIf { !res.ok }).joinToString("\n")
        return FastCommandReply("apps.launch", "${UltronEmoji.APPS} $msg", "${UltronEmoji.APPS} ${res.message}", res.ok)
    }

    private suspend fun openWebSearchReply(query: String): FastCommandReply {
        val res = device.openWebSearch(query)
        return FastCommandReply("web.search_open", "${UltronEmoji.WEB} ${res.message}", "${UltronEmoji.WEB} ${res.message}", res.ok)
    }

    private suspend fun openUrlReply(url: String): FastCommandReply {
        val res = device.openUrl(url)
        return FastCommandReply("url.open", "${UltronEmoji.WEB} ${res.message}", "${UltronEmoji.WEB} ${res.message}", res.ok)
    }

    private suspend fun setTimerReply(seconds: Int): FastCommandReply {
        val res = device.setTimer(seconds)
        return FastCommandReply("clock.timer", "${UltronEmoji.TIMER} ${res.message}", "${UltronEmoji.TIMER} ${res.message}", res.ok)
    }

    private suspend fun setAlarmReply(hour: Int, minute: Int): FastCommandReply {
        val res = device.setAlarm(hour, minute)
        return FastCommandReply("clock.alarm", "${UltronEmoji.ALARM} ${res.message}", "${UltronEmoji.ALARM} ${res.message}", res.ok)
    }

    private fun calcReply(expr: String): FastCommandReply =
        CalculatorEngine.evaluate(expr).fold(
            onSuccess = { out ->
                FastCommandReply("calc.eval", "${UltronEmoji.CALCULATOR} $expr = **$out**", "The answer is $out.", true)
            },
            onFailure = { err ->
                FastCommandReply("calc.eval", "${UltronEmoji.FAILURE} Could not calculate `$expr`: ${err.message}", "I couldn't evaluate that expression.", false)
            }
        )

    private suspend fun readClipboardReply(): FastCommandReply {
        val res = device.readClipboard()
        return FastCommandReply(
            actionId = "clipboard.read",
            responseText = if (res.ok && res.detail != "0") "${UltronEmoji.CLIPBOARD} Clipboard:\n${res.message}" else "${UltronEmoji.CLIPBOARD} ${res.message}",
            spokenText = res.message,
            succeeded = res.ok
        )
    }

    private suspend fun copyClipboardReply(text: String): FastCommandReply {
        val res = device.copyClipboard(text)
        return FastCommandReply("clipboard.write", "${UltronEmoji.CLIPBOARD} ${res.message}", "${UltronEmoji.CLIPBOARD} ${res.message}", res.ok)
    }

    private suspend fun flashlightReply(enabled: Boolean): FastCommandReply {
        val res = device.setFlashlight(enabled)
        val emoji = if (enabled) UltronEmoji.FLASHLIGHT else UltronEmoji.IDLE
        return FastCommandReply("device.flashlight", "$emoji ${res.message}", "$emoji ${res.message}", res.ok)
    }

    private suspend fun openSettingsReply(section: String?): FastCommandReply {
        val res = device.openSettings(section)
        return FastCommandReply("device.settings", res.message, res.message, res.ok)
    }

    private suspend fun rememberReply(fact: String): FastCommandReply {
        val saved = memories.remember(content = fact, category = "fact", importance = 4, provenance = "user")
        return FastCommandReply(
            actionId = "memory.save",
            responseText = "${UltronEmoji.MEMORY} Remembered: \"${saved.content}\"",
            spokenText = "Got it, I'll remember that."
        )
    }

    private suspend fun rememberRuleReply(rule: String): FastCommandReply {
        val saved = memories.remember(
            content = rule,
            category = "learned_rule",
            importance = 5,
            provenance = "user",
            scope = "global"
        )
        return FastCommandReply(
            actionId = "memory.save_rule",
            responseText = "${UltronEmoji.MEMORY} Saved learned rule: \"${saved.content}\"",
            spokenText = "Got it, I will always follow that rule."
        )
    }

    private suspend fun rememberProjectReply(note: String): FastCommandReply {
        val saved = memories.remember(
            content = note,
            category = "project",
            importance = 4,
            provenance = "user",
            scope = "ultron"
        )
        return FastCommandReply(
            actionId = "memory.save_project",
            responseText = "${UltronEmoji.MEMORY} Saved project memory: \"${saved.content}\"",
            spokenText = "Saved to project memory."
        )
    }

    private suspend fun listMemoriesReply(): FastCommandReply {
        val all = memories.listAll(25)
        if (all.isEmpty()) {
            return FastCommandReply(
                actionId = "memory.list",
                responseText = "${UltronEmoji.MEMORY} I don't have any personal memories saved yet. Say `/remember ...` or \"Remember that ...\" anytime.",
                spokenText = "I haven't saved any personal memories yet."
            )
        }
        val text = buildString {
            appendLine("${UltronEmoji.MEMORY} **Saved personal memories (${all.size}):**")
            all.forEach { appendLine("• [${it.category}] ${it.content}") }
        }.trim()
        return FastCommandReply(
            actionId = "memory.list",
            responseText = text,
            spokenText = "Here are ${all.size} things I remember: ${all.take(4).joinToString("; ") { it.content }}."
        )
    }

    private suspend fun forgetReply(query: String): FastCommandReply {
        val count = memories.forgetMatching(query)
        val msg = if (count > 0) "Forgot $count matching memory item(s) for \"$query\"."
        else "No saved memories matched \"$query\"."
        return FastCommandReply("memory.forget", "${UltronEmoji.MEMORY} $msg", "${UltronEmoji.MEMORY} $msg", succeeded = count > 0)
    }

    private fun usage(text: String) = FastCommandReply("usage", text, text, succeeded = false)

    private fun isTimeQuery(lower: String): Boolean =
        lower == "what time is it" ||
            lower == "what's the time" ||
            lower == "whats the time" ||
            lower == "current time" ||
            lower == "tell me the time" ||
            lower == "what is the date" ||
            lower == "what's today's date"

    private fun isBatteryOrDeviceQuery(lower: String): Boolean =
        lower == "battery" ||
            lower == "battery level" ||
            lower == "battery status" ||
            lower == "check my battery" ||
            lower == "what is my battery" ||
            lower == "what's my battery" ||
            lower == "device status" ||
            lower == "phone status"

    private fun isSafeShortAppTarget(target: String): Boolean {
        if (target.isBlank() || target.length > 35) return false
        val words = target.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 3) return false
        val lower = target.lowercase(Locale.getDefault())
        return lower !in BLOCKED_APP_WORDS && !lower.startsWith("a ") && !lower.startsWith("the ") && !lower.startsWith("my ")
    }

    fun parseDurationSeconds(raw: String): Int? {
        val clean = raw.trim().lowercase(Locale.getDefault())
        if (clean.isBlank()) return null
        clean.toIntOrNull()?.let { return it }

        var total = 0
        var matchedAny = false
        val tokenRegex = Regex("""(\d+)\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b""")
        tokenRegex.findAll(clean).forEach { match ->
            val value = match.groupValues[1].toIntOrNull() ?: return@forEach
            val unit = match.groupValues[2]
            matchedAny = true
            total += when {
                unit.startsWith("h") -> value * 3600
                unit.startsWith("m") -> value * 60
                else -> value
            }
        }
        return if (matchedAny && total > 0) total else null
    }

    fun parseAlarmTime(raw: String): Pair<Int, Int>? {
        val m = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE).find(raw.trim())
            ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val mer = m.groupValues[3].lowercase(Locale.getDefault())
        if (minute !in 0..59) return null
        if (mer == "pm" && hour in 1..11) hour += 12
        else if (mer == "am" && hour == 12) hour = 0
        if (hour !in 0..23) return null
        return hour to minute
    }

    companion object {
        private val OPEN_APP_NATURAL = Regex("""(?i)^(?:open|launch)\s+(.+)$""")
        private val TIMER_NATURAL = Regex("""^set\s+(?:a\s+)?timer\s+(?:for\s+)?.+$""")
        private val ALARM_NATURAL = Regex("""^set\s+(?:an\s+)?alarm\s+(?:for\s+)?.+$""")
        private val REMEMBER_NATURAL = Regex("""(?i)^remember\s+(?:that\s+)?(.{4,})$""")
        private val FORGET_NATURAL = Regex("""(?i)^forget\s+(?:about\s+)?(.{2,})$""")
        private val CALC_NATURAL = Regex("""(?i)^(?:calculate|compute|calc)\s+(.+)$""")
        private val BLOCKED_APP_WORDS = setOf(
            "it", "this", "that", "file", "link", "image", "chat", "menu", "door", "window", "account"
        )

        val HELP_TEXT = """
            ${UltronEmoji.ULTRON} **Ultron Instant Jarvis Commands (<5ms local):**
            • ${UltronEmoji.CLOCK} `/time` — current local date and time
            • ${UltronEmoji.DEVICE} `/device` — battery, charging, network & memory status
            • ${UltronEmoji.APPS} `/apps` — list launchable apps
            • ${UltronEmoji.ROCKET} `/open <app>` — open any installed app (or say "open YouTube")
            • ${UltronEmoji.TIMER} `/timer <duration>` — e.g. `/timer 5m` or "set timer for 2 minutes"
            • ${UltronEmoji.ALARM} `/alarm <HH:MM>` — e.g. `/alarm 07:30` or "set alarm for 7:30 am"
            • ${UltronEmoji.CALCULATOR} `/calc <expr>` — exact math, e.g. `/calc 15% of 240`
            • ${UltronEmoji.WEB} `/search <query>` or `/url <site>` — open web search or URL
            • ${UltronEmoji.FLASHLIGHT} `/torch on` / `/torch off` — toggle phone flashlight
            • ${UltronEmoji.CLIPBOARD} `/clip` / `/copy <text>` — read or copy clipboard
            • ${UltronEmoji.SETTINGS} `/settings [wifi|bluetooth|sound|display|battery]` — jump to settings
            • ${UltronEmoji.MEMORY} `/remember <fact>` / `/rule <rule>` / `/project <note>` / `/memory` / `/forget <topic>` — persistent 6-category memory
        """.trimIndent()
    }
}
