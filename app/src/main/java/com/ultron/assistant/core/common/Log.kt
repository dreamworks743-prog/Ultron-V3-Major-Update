package com.ultron.assistant.core.common

import android.util.Log
import com.ultron.assistant.BuildConfig

/**
 * Logging with redaction applied at the single point where a string reaches
 * logcat. Call sites cannot forget to redact because they never format the
 * final string themselves.
 *
 * Rules:
 *  - values longer than 2000 chars are truncated,
 *  - anything resembling a bearer token, api key, email or long hex blob is masked,
 *  - prompts and completions are logged only in debug builds and only when
 *    [verbosePayloads] is turned on at runtime.
 */
object UltronLog {

    @Volatile
    var verbosePayloads: Boolean = false

    private const val MAX_LEN = 2000

    private val patterns = listOf(
        Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-]{8,}""") to "$1<redacted:token>",
        Regex("""(?i)("?(api[_-]?key|authorization|password|secret)"?\s*[:=]\s*")([^"]{4,})(")""") to "$1<redacted>$4",
        Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""") to "<redacted:email>",
        Regex("""\b[0-9a-f]{32,}\b""") to "<redacted:hex>"
    )

    fun redact(raw: String): String {
        var s = raw
        for ((pattern, replacement) in patterns) s = pattern.replace(s, replacement)
        return if (s.length > MAX_LEN) s.take(MAX_LEN) + "…(${s.length} chars)" else s
    }

    fun v(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG) Log.v(tag, redact(message()))
    }

    fun d(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(tag, redact(message()))
    }

    fun i(tag: String, message: () -> String) {
        Log.i(tag, redact(message()))
    }

    fun w(tag: String, t: Throwable? = null, message: () -> String) {
        Log.w(tag, redact(message()), t)
    }

    fun e(tag: String, t: Throwable? = null, message: () -> String) {
        Log.e(tag, redact(message()), t)
    }

    /** Model prompts and completions. Off unless explicitly enabled in debug. */
    fun payload(tag: String, message: () -> String) {
        if (BuildConfig.DEBUG && verbosePayloads) Log.d("$tag/payload", redact(message()))
    }
}
