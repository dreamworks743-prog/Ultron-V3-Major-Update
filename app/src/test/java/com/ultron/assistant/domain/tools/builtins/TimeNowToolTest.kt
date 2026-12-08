package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolStatus
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeNowToolTest {

    @Test
    fun `returns the clock time with an iso string`() = runTest {
        val tool = TimeNowTool(FixedClock(1_700_000_000_000))
        val result = tool.execute(
            ToolCall("c1", "time.now", JsonObject(emptyMap())),
            ToolContext("run1", "conv1", "dev1", deadlineAtMillis = Long.MAX_VALUE)
        )
        assertEquals(ToolStatus.SUCCESS, result.status)
        assertEquals(1_700_000_000_000, result.data["epochMillis"]!!.jsonPrimitive.longOrNull)
        assertTrue(result.data["iso8601"]!!.jsonPrimitive.content.isNotBlank())
    }
}
