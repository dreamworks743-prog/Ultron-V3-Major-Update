package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.model.ToolProposal
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Reassembles tool calls from a stream.
 *
 * Two wire shapes must both work, because the second provider will arrive:
 *  - Ollama: a complete {"function":{"name":..,"arguments":{...}}} in one chunk,
 *  - OpenAI-compatible: the same call split across chunks, with arguments as a
 *    JSON string delivered a few characters at a time.
 *
 * Keyed by index, never by name, because a model may call the same tool twice
 * in one turn. Fragments are concatenated as text and parsed only once the turn
 * ends: incremental JSON parsing is where silent corruption comes from.
 */
class ToolCallAccumulator {

    private data class Slot(
        var name: String? = null,
        var objectArgs: JsonObject? = null,
        val stringArgs: StringBuilder = StringBuilder()
    )

    private val slots = linkedMapOf<Int, Slot>()

    fun isEmpty(): Boolean = slots.isEmpty()

    fun accept(index: Int, name: String?, arguments: JsonElement?) {
        val slot = slots.getOrPut(index) { Slot() }
        if (!name.isNullOrBlank()) slot.name = name
        when (arguments) {
            null -> Unit
            is JsonObject -> slot.objectArgs = arguments
            is JsonPrimitive ->
                if (arguments.isString) slot.stringArgs.append(arguments.content)
                else slot.stringArgs.append(arguments.content)
            else -> slot.objectArgs = arguments.jsonObject
        }
    }

    /**
     * Finalises every slot. Throws [UltronError.ModelBehaviour] on an
     * unparseable or non-object argument blob: that is a model failure, not a
     * transport failure, and must not be retried silently.
     */
    fun finish(): List<ToolProposal> = slots.entries.map { (index, slot) ->
        val name = slot.name
            ?: throw UltronError.ModelBehaviour("Tool call $index has no function name")

        val obj: JsonObject = slot.objectArgs ?: run {
            val raw = slot.stringArgs.toString().trim()
            if (raw.isEmpty()) JsonObject(emptyMap())
            else try {
                UltronJson.parseToJsonElement(raw) as? JsonObject
                    ?: throw UltronError.ModelBehaviour(
                        "Tool arguments for '$name' are not a JSON object", raw.take(200)
                    )
            } catch (e: UltronError) {
                throw e
            } catch (e: Exception) {
                throw UltronError.ModelBehaviour(
                    "Tool arguments for '$name' are not valid JSON: ${e.message}",
                    raw.take(200)
                )
            }
        }

        ToolProposal(
            index = index,
            toolName = name,
            arguments = obj,
            argumentsRaw = slot.objectArgs?.toString() ?: slot.stringArgs.toString()
        )
    }

    fun reset() = slots.clear()
}
