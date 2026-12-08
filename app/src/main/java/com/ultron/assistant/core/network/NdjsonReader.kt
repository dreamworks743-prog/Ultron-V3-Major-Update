package com.ultron.assistant.core.network

import com.ultron.assistant.core.common.UltronError
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line

/**
 * Reads newline-delimited JSON from a streaming response.
 *
 * Three behaviours matter and are each covered by a test:
 *  1. blank lines are skipped (servers emit them as keep-alives),
 *  2. a line longer than [MAX_LINE_BYTES] aborts rather than growing unbounded,
 *  3. the caller's lambda controls back-pressure: nothing is buffered ahead.
 */
object NdjsonReader {

    const val MAX_LINE_BYTES = 2 * 1024 * 1024 // 2 MB per line is already absurd

    suspend inline fun forEachLine(
        channel: ByteReadChannel,
        crossinline onLine: suspend (String) -> Boolean
    ) {
        while (!channel.isClosedForRead) {
            val line = channel.readUTF8Line(MAX_LINE_BYTES) ?: break
            if (line.isBlank()) continue
            val keepGoing = onLine(line)
            if (!keepGoing) break
        }
    }

    /** Parses one NDJSON line, converting any failure into a contract error. */
    inline fun <reified T> parseLine(line: String): T = try {
        UltronJson.decodeFromString<T>(line)
    } catch (e: Exception) {
        throw UltronError.ProviderContract(
            "Could not parse stream line: ${e.message}", e
        )
    }
}
