package com.ultron.assistant.core.common

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Deterministic JSON encoding so the same logical input always hashes the same.
 * Object keys are sorted; whitespace is removed; primitives keep their original
 * textual form. Two inputs that differ only in key order produce one hash, and
 * two that differ in any value produce two.
 */
object CanonicalJson {

    fun encode(element: JsonElement): String = buildString { appendElement(element) }

    private fun StringBuilder.appendElement(element: JsonElement) {
        when (element) {
            is JsonObject -> {
                append('{')
                element.entries
                    .sortedBy { it.key }
                    .forEachIndexed { index, (key, value) ->
                        if (index > 0) append(',')
                        append('"').append(escape(key)).append('"').append(':')
                        appendElement(value)
                    }
                append('}')
            }
            is JsonArray -> {
                append('[')
                element.forEachIndexed { index, value ->
                    if (index > 0) append(',')
                    appendElement(value)
                }
                append(']')
            }
            is JsonNull -> append("null")
            is JsonPrimitive -> {
                if (element.isString) append('"').append(escape(element.content)).append('"')
                else append(element.content)
            }
        }
    }

    private fun escape(raw: String): String = buildString {
        raw.forEach { c ->
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }
}
