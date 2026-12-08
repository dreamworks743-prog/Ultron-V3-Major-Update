package com.ultron.assistant.domain.pipeline

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.json.JsonSchemaValidator
import com.ultron.assistant.domain.approval.ApprovalDecision
import com.ultron.assistant.domain.approval.ApprovalStore
import com.ultron.assistant.domain.pipeline.stages.*
import com.ultron.assistant.domain.tools.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPipelineTest {

    private val clock = FixedClock(1_000)

    private fun readOnlyTool(id: String = "time.now") = object : UltronTool {
        override val manifest = ToolManifest(
            id = id, version = "1.0.0", title = "t", description = "d",
            risk = RiskLevel.READ_ONLY,
            inputSchema = buildJsonObject { put("type", "object") },
            approval = ApprovalMode.NEVER, timeoutSeconds = 5, idempotent = true
        )
        override suspend fun execute(call: ToolCall, context: ToolContext) = ToolResult(
            call.callId, id, ToolStatus.SUCCESS,
            buildJsonObject { put("ok", true) }, startedAt = 1_000, finishedAt = 1_001
        )
    }

    private fun writeTool() = object : UltronTool {
        override val manifest = ToolManifest(
            id = "reminder.create_draft", version = "1.0.0", title = "Reminder", description = "d",
            risk = RiskLevel.REVERSIBLE_WRITE,
            inputSchema = buildJsonObject { put("type", "object") },
            approval = ApprovalMode.ONCE_PER_CONVERSATION, timeoutSeconds = 5, idempotent = false
        )
        override suspend fun execute(call: ToolCall, context: ToolContext) = ToolResult(
            call.callId, manifest.id, ToolStatus.SUCCESS,
            buildJsonObject { put("draftId", "rmd_1") },
            evidence = buildJsonObject { put("draftId", "rmd_1") },
            startedAt = 1_000, finishedAt = 1_001
        )
    }

    private fun pipelineFor(
        tools: Set<UltronTool>,
        approvals: ApprovalStore,
        remaining: Int = 5,
        seen: MutableSet<String> = mutableSetOf()
    ): Pair<ToolPipeline, ToolRegistry> {
        val registry = ToolRegistry(tools)
        val pipeline = ToolPipeline(
            listOf(
                ParseStage(),
                ExistsStage(registry),
                CapableStage(registry),
                GrantedStage(registry) { true },
                ValidateStage(registry, JsonSchemaValidator()),
                RiskStage(registry),
                ApproveStage(registry, approvals, clock) { id, _ -> "Run $id" },
                BudgetStage { remaining },
                DedupeStage({ seen }, { id -> registry.get(id)?.manifest?.idempotent == true }),
                ExecuteStage(registry, clock),
                ObserveStage(),
                VerifyStage()
            )
        )
        return pipeline to registry
    }

    private fun call(toolId: String, input: JsonObject = JsonObject(emptyMap())) =
        ToolCall("c1", toolId, input)

    private fun ctx() = ToolContext("run1", "conv1", "dev1", deadlineAtMillis = 9_999_999)

    @Test
    fun `read only tool runs without approval`() = runTest {
        val (pipeline, _) = pipelineFor(setOf(readOnlyTool()), ApprovalStore(clock))
        val result = pipeline.run(call("time.now"), ctx(), "conv1")
        assertTrue(result is ToolPipeline.PipelineResult.Completed)
        assertEquals(ToolStatus.SUCCESS, (result as ToolPipeline.PipelineResult.Completed).result.status)
    }

    @Test
    fun `unknown tool is rejected at exists`() = runTest {
        val (pipeline, _) = pipelineFor(setOf(readOnlyTool()), ApprovalStore(clock))
        val result = pipeline.run(call("ghost.tool"), ctx(), "conv1")
        val rejected = result as ToolPipeline.PipelineResult.Rejected
        assertEquals("exists", rejected.stage)
    }

    @Test
    fun `write tool pauses for approval the first time`() = runTest {
        val (pipeline, _) = pipelineFor(setOf(writeTool()), ApprovalStore(clock))
        val result = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertTrue(result is ToolPipeline.PipelineResult.Paused)
    }

    @Test
    fun `approved write tool runs on the second pass`() = runTest {
        val approvals = ApprovalStore(clock)
        val (pipeline, _) = pipelineFor(setOf(writeTool()), approvals)

        val paused = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        val hash = (paused as ToolPipeline.PipelineResult.Paused).hash
        approvals.decide(hash, ApprovalDecision.APPROVED)

        val result = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertTrue(result is ToolPipeline.PipelineResult.Completed)
    }

    @Test
    fun `denied write tool is rejected at approve`() = runTest {
        val approvals = ApprovalStore(clock)
        val (pipeline, _) = pipelineFor(setOf(writeTool()), approvals)

        val paused = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        val hash = (paused as ToolPipeline.PipelineResult.Paused).hash
        approvals.decide(hash, ApprovalDecision.DENIED)

        val result = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertEquals("approve", (result as ToolPipeline.PipelineResult.Rejected).stage)
    }

    @Test
    fun `exhausted budget rejects at budget stage`() = runTest {
        val (pipeline, _) = pipelineFor(setOf(readOnlyTool("conversation.search")), ApprovalStore(clock), remaining = 0)
        // conversation.search is idempotent read-only, so it reaches budget
        val result = pipeline.run(call("conversation.search"), ctx(), "conv1")
        assertEquals("budget", (result as ToolPipeline.PipelineResult.Rejected).stage)
    }

    @Test
    fun `duplicate non idempotent call is rejected at dedupe`() = runTest {
        val seen = mutableSetOf<String>()
        val approvals = ApprovalStore(clock)
        val (pipeline, _) = pipelineFor(setOf(writeTool()), approvals, seen = seen)

        // approve first so it reaches dedupe
        val paused = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        val hash = (paused as ToolPipeline.PipelineResult.Paused).hash
        approvals.decide(hash, ApprovalDecision.APPROVED)

        val first = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertTrue(first is ToolPipeline.PipelineResult.Completed)

        // Approval is single-use: the same call again must be re-approved,
        // and once approved it is subject to de-duplication.
        val paused2 = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertTrue(paused2 is ToolPipeline.PipelineResult.Paused)
        val hash2 = (paused2 as ToolPipeline.PipelineResult.Paused).hash
        approvals.decide(hash2, ApprovalDecision.APPROVED)

        val second = pipeline.run(call("reminder.create_draft"), ctx(), "conv1")
        assertEquals("dedupe", (second as ToolPipeline.PipelineResult.Rejected).stage)
    }

    @Test
    fun `prohibited tool never runs`() = runTest {
        val prohibited = object : UltronTool {
            override val manifest = ToolManifest(
                "danger.wipe", "1.0.0", "Wipe", "d", RiskLevel.PROHIBITED,
                buildJsonObject { put("type", "object") }, approval = ApprovalMode.ALWAYS,
                timeoutSeconds = 5, idempotent = false
            )
            override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult =
                error("must never be called")
        }
        val (pipeline, _) = pipelineFor(setOf(prohibited), ApprovalStore(clock))
        val result = pipeline.run(call("danger.wipe"), ctx(), "conv1")
        assertEquals("capable", (result as ToolPipeline.PipelineResult.Rejected).stage)
    }
}
