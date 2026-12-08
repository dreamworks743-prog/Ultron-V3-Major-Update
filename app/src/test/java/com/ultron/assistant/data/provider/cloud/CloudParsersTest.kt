package com.ultron.assistant.data.provider.cloud

import com.ultron.assistant.core.common.UltronError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudParsersTest {

    @Test
    fun geminiFrameSeparatesThoughtsAndReadsUsage() {
        val frame = CloudParsers.geminiFrame(
            """{"candidates":[{"content":{"parts":[{"text":"hid","thought":true},{"text":"Hello"}]},"finishReason":"STOP"}],
               "usageMetadata":{"promptTokenCount":7,"candidatesTokenCount":3}}"""
        )
        assertEquals("Hello", frame.text)
        assertEquals("hid", frame.thinking)
        assertEquals("STOP", frame.finishReason)
        assertEquals(7, frame.usage!!.tokensIn)
        assertEquals(3, frame.usage!!.tokensOut)
    }

    @Test
    fun emptyUsageFrameYieldsNothing() {
        val frame = CloudParsers.geminiFrame("""{"usageMetadata":{}}""")
        assertEquals("", frame.text)
        assertNull(frame.usage)
    }

    @Test
    fun blockedPromptIsATypedError() {
        val e = assertThrows(UltronError.Validation::class.java) {
            CloudParsers.geminiFrame("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
        }
        assertTrue(e.message.contains("SAFETY"))
    }

    @Test
    fun openAiDeltas() {
        assertEquals("Hi", CloudParsers.openAiDelta("""{"choices":[{"delta":{"content":"Hi"}}]}"""))
        assertEquals("", CloudParsers.openAiDelta("""{"choices":[{"delta":{"content":null}}]}"""))
        assertEquals("", CloudParsers.openAiDelta("[DONE]"))
        assertEquals("", CloudParsers.openAiDelta(""))

        val reasoning = CloudParsers.openAiParsedDelta("""{"choices":[{"delta":{"reasoning_content":"step 1","content":"ans"}}]}""")
        assertEquals("step 1", reasoning.thinking)
        assertEquals("ans", reasoning.text)
    }

    @Test
    fun apiErrorShapes() {
        assertEquals("API key not valid", CloudParsers.apiError("""{"error":{"code":400,"message":"API key not valid"}}"""))
        assertEquals("nope", CloudParsers.apiError("""{"error":"nope"}"""))
        assertEquals(
            "Authentication failed",
            CloudParsers.apiError("""{"status":401,"title":"Unauthorized","detail":"Authentication failed"}""")
        )
        assertEquals("plain", CloudParsers.apiError("plain"))
        assertNotNull(CloudParsers.apiError(""))
    }
}
