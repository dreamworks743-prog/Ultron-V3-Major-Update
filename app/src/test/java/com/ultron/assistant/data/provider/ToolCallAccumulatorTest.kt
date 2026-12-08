package com.ultron.assistant.data.provider

import com.ultron.assistant.core.common.UltronError
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolCallAccumulatorTest {

    @Test
    fun `ollama object arguments arrive whole`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, "time.now", buildJsonObject { put("tz", JsonPrimitive("Asia/Kolkata")) })
        val out = acc.finish()
        assertEquals(1, out.size)
        assertEquals("time.now", out[0].toolName)
        assertEquals("Asia/Kolkata", out[0].arguments["tz"]!!.jsonPrimitive.content)
    }

    @Test
    fun `openai style string fragments are concatenated then parsed once`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, "calendar.create", JsonPrimitive("{\"ti"))
        acc.accept(0, null, JsonPrimitive("tle\":\"Call"))
        acc.accept(0, null, JsonPrimitive(" Priya\"}"))
        val out = acc.finish()
        assertEquals("Call Priya", out[0].arguments["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `same tool twice in one turn keeps both by index`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, "reminder.create", buildJsonObject { put("t", JsonPrimitive("a")) })
        acc.accept(1, "reminder.create", buildJsonObject { put("t", JsonPrimitive("b")) })
        val out = acc.finish()
        assertEquals(2, out.size)
        assertEquals("a", out[0].arguments["t"]!!.jsonPrimitive.content)
        assertEquals("b", out[1].arguments["t"]!!.jsonPrimitive.content)
    }

    @Test
    fun `invalid json is a model behaviour error not a transport error`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, "x", JsonPrimitive("{not json"))
        val e = assertThrows(UltronError.ModelBehaviour::class.java) { acc.finish() }
        assertEquals("model_behaviour", e.code)
        assertEquals(false, e.retryable)
    }

    @Test
    fun `missing name fails loudly`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, null, JsonPrimitive("{}"))
        assertThrows(UltronError.ModelBehaviour::class.java) { acc.finish() }
    }

    @Test
    fun `empty arguments become an empty object`() {
        val acc = ToolCallAccumulator()
        acc.accept(0, "time.now", null)
        assertEquals(0, acc.finish()[0].arguments.size)
    }
}
