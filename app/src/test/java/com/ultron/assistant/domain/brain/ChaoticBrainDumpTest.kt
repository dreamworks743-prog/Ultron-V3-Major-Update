package com.ultron.assistant.domain.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaoticBrainDumpTest {

    @Test
    fun `task intent holds all fields`() {
        val intent = TaskIntent(
            id = "intent_1",
            type = TaskType.REMINDER,
            description = "Call Jack at 4pm",
            confidence = 0.85f
        )
        assertEquals("intent_1", intent.id)
        assertEquals(TaskType.REMINDER, intent.type)
        assertEquals("Call Jack at 4pm", intent.description)
        assertEquals(0.85f, intent.confidence, 0.001f)
    }

    @Test
    fun `task result holds all fields`() {
        val result = TaskResult(
            intentId = "intent_1",
            type = TaskType.CALCULATION,
            status = TaskStatus.SUCCESS,
            message = "25% of 600 = 150"
        )
        assertEquals("intent_1", result.intentId)
        assertEquals(TaskType.CALCULATION, result.type)
        assertEquals(TaskStatus.SUCCESS, result.status)
        assertEquals("25% of 600 = 150", result.message)
    }

    @Test
    fun `execution briefing holds all fields`() {
        val results = listOf(
            TaskResult("i1", TaskType.REMINDER, TaskStatus.SUCCESS, "Reminder set"),
            TaskResult("i2", TaskType.MESSAGE, TaskStatus.FAILED, "Message failed")
        )
        val briefing = ExecutionBriefing(
            totalIntents = 2,
            succeeded = 1,
            failed = 1,
            results = results,
            briefingText = "Executive briefing: 1 of 2 task(s) completed."
        )
        assertEquals(2, briefing.totalIntents)
        assertEquals(1, briefing.succeeded)
        assertEquals(1, briefing.failed)
        assertEquals(2, briefing.results.size)
    }

    @Test
    fun `task type enum has all types`() {
        assertEquals(6, TaskType.values().size)
    }

    @Test
    fun `task status enum has all statuses`() {
        assertEquals(3, TaskStatus.values().size)
    }

    @Test
    fun `brain dump data class holds all fields`() {
        val dump = BrainDump(
            id = "dump_1",
            type = TaskType.REMINDER,
            description = "Call Jack",
            confidence = 0.9f
        )
        assertEquals("dump_1", dump.id)
        assertEquals(TaskType.REMINDER, dump.type)
        assertEquals("Call Jack", dump.description)
        assertEquals(0.9f, dump.confidence, 0.001f)
    }
}
