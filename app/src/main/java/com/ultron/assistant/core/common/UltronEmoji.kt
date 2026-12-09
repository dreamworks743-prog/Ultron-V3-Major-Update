package com.ultron.assistant.core.common

/**
 * Ultron's consistent emoji personality. Every user-facing status, notice,
 * error, and instant reply carries an emoji so the assistant's state is
 * instantly legible at a glance — no scripted talk, just honest feeling.
 *
 * Ultron is calm, precise, in control, and warm. One emoji per message,
 * never a string of them, never replacing words.
 */
object UltronEmoji {
    // Identity & presence
    const val ULTRON = "🤖"
    const val READY = "✅"
    const val LISTENING = "🎙️"
    const val THINKING = "💭"
    const val ANSWERING = "✍️"
    const val SPEAKING = "🔊"
    const val IDLE = "💤"

    // Actions & outcomes
    const val SUCCESS = "✅"
    const val FAILURE = "❌"
    const val WARNING = "⚠️"
    const val INFO = "ℹ️"
    const val HELP = "❓"
    const val APPROVED = "👍"
    const val DENIED = "🚫"
    const val CANCELLED = "⏹️"
    const val WAITING = "⏳"
    const val DONE = "🎉"

    // Device & system
    const val DEVICE = "📱"
    const val BATTERY = "🔋"
    const val FLASHLIGHT = "🔦"
    const val PHONE = "📞"
    const val VOLUME = "🔊"
    const val MEDIA = "🎵"
    const val CLOCK = "⏰"
    const val TIMER = "⏱️"
    const val ALARM = "🔔"
    const val APPS = "📦"
    const val CLIPBOARD = "📋"
    const val MEMORY = "🧠"
    const val CALCULATOR = "🧮"
    const val WEB = "🌐"
    const val SETTINGS = "⚙️"

    // Voice & speech
    const val MIC = "🎤"
    const val VOICE = "🗣️"
    const val EAR = "👂"
    const val MOUTH = "👅"
    const val PAUSED = "⏸️"

    // Trust & security
    const val TRUST = "🛡️"
    const val SECRET = "🔐"
    const val LOCK = "🔒"
    const val UNLOCK = "🔓"
    const val APPROVAL = "🔒"
    const val AUDIT = "📋"
    const val SOURCE = "📂"
    const val BUG = "🐛"
    const val VERIFIED = "✔️"
    const val UNVERIFIED = "❓"

    // Warm & human
    const val HEART = "🥰"
    const val WAVE = "👋"
    const val STAR = "⭐"
    const val ROCKET = "🚀"
    const val MAGIC = "✨"
    const val FIRE = "🔥"

    /** Warm opening used by instant replies and voice greetings. */
    fun greet(): String = "$ULTRON $HEART"

    /** Status dot text for the UI phase label (Ready / Listening / …). */
    fun phase(label: String): String = when (label.lowercase()) {
        "ready" -> "$READY Ready"
        "listening" -> "$LISTENING Listening…"
        "thinking" -> "$THINKING Thinking…"
        "answering" -> "$ANSWERING Answering…"
        "speaking" -> "$SPEAKING Speaking…"
        else -> "$IDLE $label"
    }

    /** One emoji + short label for a tool outcome shown to the user. */
    fun toolResult(status: String): String = when (status) {
        "SUCCESS" -> "$SUCCESS Done"
        "FAILED" -> "$FAILURE Failed"
        "REJECTED" -> "$DENIED Denied"
        "TIMED_OUT" -> "$WARNING Timed out"
        "CANCELLED" -> "$CANCELLED Cancelled"
        else -> "$INFO $status"
    }
}
