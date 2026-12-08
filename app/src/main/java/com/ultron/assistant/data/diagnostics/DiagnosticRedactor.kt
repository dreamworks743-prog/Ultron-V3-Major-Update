package com.ultron.assistant.data.diagnostics

object DiagnosticRedactor {

    fun redact(raw: String): String =
        raw
            .replace(BEARER, "Bearer [REDACTED]")
            .replace(API_KEY, "$1=[REDACTED]")
            .replace(KNOWN_KEY_PREFIX, "[KEY_REDACTED]")
            .replace(BASE64_BLOB, "[BASE64 REDACTED]")
            .replace(FILE_PATH, "/data/user/0/com.ultron.assistant/[REDACTED]")
            .take(MAX_CHARS)

    private val BEARER = Regex(
        "Bearer\\s+[A-Za-z0-9._~+/=-]+",
        RegexOption.IGNORE_CASE
    )

    private val API_KEY = Regex(
        "(api[_-]?key|token|secret)\\s*[=:]\\s*[^\\s,;]+",
        RegexOption.IGNORE_CASE
    )

    private val KNOWN_KEY_PREFIX = Regex(
        "\\b(?:gsk_|csk-|sk-or-v1-|nvapi-|AIza)[A-Za-z0-9._~+/-]{8,}\\b"
    )

    private val BASE64_BLOB = Regex(
        "[A-Za-z0-9+/]{256,}={0,2}"
    )

    private val FILE_PATH = Regex(
        "/data/user/0/com\\.ultron\\.assistant/[^\\s:]+"
    )

    private const val MAX_CHARS = 40_000
}
