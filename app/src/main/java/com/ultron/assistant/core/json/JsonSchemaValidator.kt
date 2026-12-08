package com.ultron.assistant.core.json

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A small, deliberately strict JSON Schema subset validator for tool inputs.
 *
 * Supported keywords: type (string, integer, number, boolean, object, array,
 * null), properties, required, additionalProperties (boolean), items, enum,
 * minLength, maxLength, minimum, maximum, minItems, maxItems and pattern.
 *
 * Any other keyword is ignored rather than guessed at. A keyword that matters
 * for safety should be enforced by the tool itself; this validator exists so a
 * malformed model call is rejected with a readable message before execution.
 */
@Singleton
class JsonSchemaValidator @Inject constructor() {

    /** Returns human-readable problems; an empty list means the input is valid. */
    fun validate(schema: JsonObject, input: JsonElement): List<String> {
        val errors = mutableListOf<String>()
        check(schema, input, "input", errors)
        return errors
    }

    private fun check(
        schema: JsonObject,
        value: JsonElement,
        path: String,
        errors: MutableList<String>
    ) {
        val type = (schema["type"] as? JsonPrimitive)?.content
        if (type != null && !matchesType(type, value)) {
            errors += "$path must be $type"
            return
        }

        schema["enum"]?.let { allowed ->
            val options = runCatching { allowed.jsonArray }.getOrNull()
            if (options != null && options.none { it == value }) {
                errors += "$path must be one of ${options.joinToString(", ") { it.toString() }}"
                return
            }
        }

        when (value) {
            is JsonObject -> checkObject(schema, value, path, errors)
            is JsonArray -> checkArray(schema, value, path, errors)
            is JsonPrimitive -> if (value !is JsonNull) checkPrimitive(schema, value, path, errors)
        }
    }

    private fun checkObject(
        schema: JsonObject,
        value: JsonObject,
        path: String,
        errors: MutableList<String>
    ) {
        val properties = (schema["properties"] as? JsonObject) ?: JsonObject(emptyMap())

        (schema["required"] as? JsonArray)?.forEach { name ->
            val key = name.jsonPrimitive.content
            if (key !in value) errors += "$path.$key is required"
        }

        val additionalAllowed = (schema["additionalProperties"] as? JsonPrimitive)
            ?.booleanOrNull ?: true

        for ((key, child) in value) {
            val childSchema = properties[key]?.let { runCatching { it.jsonObject }.getOrNull() }
            if (childSchema != null) {
                check(childSchema, child, "$path.$key", errors)
            } else if (!additionalAllowed) {
                errors += "$path.$key is not an allowed field"
            }
        }
    }

    private fun checkArray(
        schema: JsonObject,
        value: JsonArray,
        path: String,
        errors: MutableList<String>
    ) {
        (schema["minItems"] as? JsonPrimitive)?.longOrNull?.let {
            if (value.size < it) errors += "$path needs at least $it items"
        }
        (schema["maxItems"] as? JsonPrimitive)?.longOrNull?.let {
            if (value.size > it) errors += "$path allows at most $it items"
        }
        val items = (schema["items"] as? JsonObject) ?: return
        value.forEachIndexed { index, element -> check(items, element, "$path[$index]", errors) }
    }

    private fun checkPrimitive(
        schema: JsonObject,
        value: JsonPrimitive,
        path: String,
        errors: MutableList<String>
    ) {
        if (value.isString) {
            val text = value.content
            (schema["minLength"] as? JsonPrimitive)?.longOrNull?.let {
                if (text.length < it) errors += "$path must be at least $it characters"
            }
            (schema["maxLength"] as? JsonPrimitive)?.longOrNull?.let {
                if (text.length > it) errors += "$path must be at most $it characters"
            }
            (schema["pattern"] as? JsonPrimitive)?.content?.let { pattern ->
                val regex = runCatching { Regex(pattern) }.getOrNull()
                if (regex != null && !regex.containsMatchIn(text)) {
                    errors += "$path does not match the required format"
                }
            }
            return
        }

        val number = value.doubleOrNull ?: return
        (schema["minimum"] as? JsonPrimitive)?.doubleOrNull?.let {
            if (number < it) errors += "$path must be at least ${it.trimmed()}"
        }
        (schema["maximum"] as? JsonPrimitive)?.doubleOrNull?.let {
            if (number > it) errors += "$path must be at most ${it.trimmed()}"
        }
    }

    private fun matchesType(type: String, value: JsonElement): Boolean = when (type) {
        "object" -> value is JsonObject
        "array" -> value is JsonArray
        "null" -> value is JsonNull
        "string" -> value is JsonPrimitive && value !is JsonNull && value.isString
        "boolean" -> value is JsonPrimitive && value !is JsonNull && !value.isString &&
            value.booleanOrNull != null
        "integer" -> value is JsonPrimitive && value !is JsonNull && !value.isString &&
            value.longOrNull != null
        "number" -> value is JsonPrimitive && value !is JsonNull && !value.isString &&
            value.doubleOrNull != null
        else -> true
    }

    private fun Double.trimmed(): String =
        if (this == kotlin.math.floor(this)) toLong().toString() else toString()
}
