package com.ultron.assistant.domain.planner

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.data.intelligence.ArchKnowledgeRepository
import com.ultron.assistant.data.intelligence.FullSourceFile
import com.ultron.assistant.domain.approval.ApprovalHash
import com.ultron.assistant.domain.intelligence.RepairBriefGenerator
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
import com.ultron.assistant.domain.intelligence.SelfInvestigationGrounder
import com.ultron.assistant.domain.model.ToolProposal
import com.ultron.assistant.domain.policy.GovernanceLevel
import com.ultron.assistant.domain.policy.GovernancePolicy
import com.ultron.assistant.domain.proactive.ProactivePolicy
import com.ultron.assistant.domain.repository.MemoryCategory
import com.ultron.assistant.domain.repository.UserMemory
import com.ultron.assistant.domain.repository.UserMemoryRepository
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolRegistry
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import com.ultron.assistant.domain.tools.builtins.SystemReadSourceTool
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrahmaBlueprintSystemsTest {

    private class FakeMemoryRepository : UserMemoryRepository {
        val items = mutableListOf<UserMemory>()
        override fun observeAll(): Flow<List<UserMemory>> = flowOf(items.toList())
        override suspend fun listAll(limit: Int): List<UserMemory> = items.take(limit)
        override suspend fun search(query: String, scope: String, limit: Int): List<UserMemory> =
            items.filter { it.content.contains(query, ignoreCase = true) }.take(limit)
        override suspend fun topForContext(query: String?, scope: String, limit: Int): List<UserMemory> =
            items.filterNot { it.category == MemoryCategory.LEARNED_RULE }.take(limit)
        override suspend fun learnedRules(limit: Int): List<UserMemory> =
            items.filter { it.category == MemoryCategory.LEARNED_RULE }.take(limit)
        override suspend fun remember(
            content: String,
            category: String,
            key: String?,
            importance: Int,
            provenance: String,
            confidence: Int,
            scope: String
        ): UserMemory {
            val m = UserMemory("id_${items.size + 1}", category, key ?: "k", content, importance, 1L, 1L, provenance, confidence, scope)
            items += m
            return m
        }
        override suspend fun getById(id: String): UserMemory? = items.firstOrNull { it.id == id }
        override suspend fun forgetById(id: String): Boolean = items.removeAll { it.id == id }
        override suspend fun forgetMatching(query: String): Int = 0
    }

    private fun stubTool(
        id: String,
        risk: RiskLevel = RiskLevel.READ_ONLY,
        approval: ApprovalMode = ApprovalMode.NEVER,
        idempotent: Boolean = true
    ): UltronTool = object : UltronTool {
        override val manifest = ToolManifest(
            id = id,
            version = "1.0.0",
            title = id,
            description = id,
            risk = risk,
            inputSchema = buildJsonObject { put("type", "object") },
            approval = approval,
            timeoutSeconds = 10,
            idempotent = idempotent
        )
        override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult =
            ToolResult(call.callId, id, ToolStatus.SUCCESS, JsonObject(emptyMap()), startedAt = 0L, finishedAt = 1L)
    }

    @Test
    fun `brahma planner partitions concurrent read waves and serializes writes`() {
        val clock = FixedClock(10_000L)
        val planner = BrahmaPlanEngine(clock)
        val registry = ToolRegistry(
            setOf(
                stubTool("time.now", RiskLevel.READ_ONLY, ApprovalMode.NEVER, idempotent = true),
                stubTool("device.status", RiskLevel.READ_ONLY, ApprovalMode.NEVER, idempotent = true),
                stubTool("apps.launch", RiskLevel.REVERSIBLE_WRITE, ApprovalMode.ONCE_PER_CONVERSATION, idempotent = false),
                stubTool("memory.search", RiskLevel.READ_ONLY, ApprovalMode.NEVER, idempotent = true)
            )
        )

        val proposals = listOf(
            ToolProposal(0, "time.now", JsonObject(emptyMap()), "{}"),
            ToolProposal(1, "device.status", JsonObject(emptyMap()), "{}"),
            ToolProposal(2, "apps.launch", buildJsonObject { put("name", "YouTube") }, """{"name":"YouTube"}"""),
            ToolProposal(3, "memory.search", buildJsonObject { put("query", "music") }, """{"query":"music"}""")
        )

        val waves = planner.partitionRoundIntoWaves(proposals, registry)
        assertEquals(3, waves.size)
        assertEquals(listOf("time.now", "device.status"), waves[0].map { it.toolName })
        assertEquals(listOf("apps.launch"), waves[1].map { it.toolName })
        assertEquals(listOf("memory.search"), waves[2].map { it.toolName })
    }

    @Test
    fun `failure classifier categorizes network rate limits timeouts and tool denials accurately`() {
        assertEquals(
            FailureCategory.RATE_LIMIT,
            FailureClassifier.classifyError(UltronError.TransientProvider("HTTP 429 rate limited", null))
        )
        assertEquals(
            FailureCategory.TEMPORARY_NETWORK,
            FailureClassifier.classifyError(UltronError.Unreachable("offline"))
        )
        assertEquals(
            FailureCategory.TIMEOUT,
            FailureClassifier.classifyError(UltronError.Timeout("timed out", UltronError.Timeout.Phase.FIRST_TOKEN))
        )
        assertEquals(
            FailureCategory.APPROVAL_DENIED,
            FailureClassifier.classifyToolError("approve.denied", "User declined")
        )
        assertEquals(
            FailureCategory.PERMISSION_DENIED,
            FailureClassifier.classifyToolError("granted.missing", "RECORD_AUDIO required")
        )
    }

    @Test
    fun `action verifier verifies real memory persistence and rejects empty success claims`() = runTest {
        val mem = FakeMemoryRepository()
        val verifier = ActionVerifier(mem)

        val emptyClaim = ToolResult(
            callId = "c1",
            toolId = "apps.launch",
            status = ToolStatus.SUCCESS,
            data = JsonObject(emptyMap()),
            evidence = JsonObject(emptyMap()),
            startedAt = 1L,
            finishedAt = 2L
        )
        assertFalse(verifier.verify(emptyClaim).verified)

        val unpersistedMemSave = ToolResult(
            callId = "c2",
            toolId = "memory.save",
            status = ToolStatus.SUCCESS,
            data = buildJsonObject { put("content", "Likes green tea") },
            evidence = buildJsonObject { put("memoryId", "m1") },
            startedAt = 1L,
            finishedAt = 2L
        )
        assertFalse(verifier.verify(unpersistedMemSave).verified)

        mem.remember("Likes green tea", category = MemoryCategory.PREFERENCE)
        val verifiedSave = verifier.verify(unpersistedMemSave)
        assertTrue(verifiedSave.verified)
        assertEquals("VERIFIED", verifiedSave.status)
    }

    @Test
    fun `governance policy classifies levels 0 to 3 and invalidates approval hashes when arguments change`() {
        assertEquals(GovernanceLevel.LEVEL_0_READ, GovernancePolicy.classifyTool("time.now", RiskLevel.READ_ONLY))
        assertEquals(GovernanceLevel.LEVEL_1_OBSERVE, GovernancePolicy.classifyTool("device.status", RiskLevel.READ_ONLY))
        assertEquals(GovernanceLevel.LEVEL_2_ACT, GovernancePolicy.classifyTool("clock.timer", RiskLevel.REVERSIBLE_WRITE))
        assertEquals(GovernanceLevel.LEVEL_3_CONFIRM, GovernancePolicy.classifyTool("http.fetch", RiskLevel.EXTERNAL))
        assertEquals(GovernanceLevel.LEVEL_3_CONFIRM, GovernancePolicy.classifyTool("memory.forget", RiskLevel.REVERSIBLE_WRITE))

        val h1 = ApprovalHash.of("http.fetch", "1.0", buildJsonObject { put("url", "https://example.com") })
        val h2 = ApprovalHash.of("http.fetch", "1.0", buildJsonObject { put("url", "https://evil.test") })
        assertNotEquals(h1, h2)
    }

    @Test
    fun `proactive quiet hours handles overnight wrap around accurately`() {
        assertTrue(ProactivePolicy.isWithinQuietHours(22, 22, 7))
        assertTrue(ProactivePolicy.isWithinQuietHours(23, 22, 7))
        assertTrue(ProactivePolicy.isWithinQuietHours(3, 22, 7))
        assertFalse(ProactivePolicy.isWithinQuietHours(7, 22, 7))
        assertFalse(ProactivePolicy.isWithinQuietHours(14, 22, 7))
    }

    @Test
    fun `self investigation grounder triggers on source code slow replies and file names`() {
        val grounder = SelfInvestigationGrounder(object : SelfInvestigationGateway {
            override suspend fun investigateForChat(focusQuery: String): String = ""
        })
        assertTrue(grounder.shouldInvestigate("Hey Ultron, how's your new body?"))
        assertTrue(grounder.shouldInvestigate("now u have full source code visible see it how's it"))
        assertTrue(grounder.shouldInvestigate("why are u replying to slow what's problem"))
        assertTrue(grounder.shouldInvestigate("check RunExecutor.kt and GeminiAdapter.kt"))
        assertFalse(grounder.shouldInvestigate("Tell me a short bedtime story"))

        val md = RepairBriefGenerator.generateMarkdown(
            title = "Voice pause check",
            versionName = "2.0.0",
            versionCode = 2,
            snapshotHash = "abc123def",
            expectedBehaviour = "Microphone pauses cleanly.",
            actualEvidence = "STT error timeout",
            affectedModules = listOf("feature/chat/ChatViewModel.kt")
        )
        assertTrue(md.contains("abc123def"))
        assertTrue(md.contains("ChatViewModel.kt"))
        assertTrue(md.contains("./gradlew testDebugUnitTest assembleDebug"))
    }

    @Test
    fun `system read source tool lists paths and slices numbered source content`() = runTest {
        val clock = FixedClock(100L)
        val archRepo = mockk<ArchKnowledgeRepository> {
            coEvery { allSourcePaths() } returns listOf(
                "app/src/main/java/com/ultron/assistant/domain/run/RunExecutor.kt",
                "app/src/main/java/com/ultron/assistant/data/provider/cloud/GeminiAdapter.kt"
            )
            coEvery { readFullSource("GeminiAdapter.kt", limit = 3) } returns listOf(
                FullSourceFile(
                    path = "app/src/main/java/com/ultron/assistant/data/provider/cloud/GeminiAdapter.kt",
                    symbol = "GeminiAdapter",
                    layer = "data.provider",
                    sha = "deadbeef",
                    lineCount = 3,
                    content = "package test\nclass GeminiAdapter {\n}"
                )
            )
        }
        val tool = SystemReadSourceTool(archRepo, clock)
        val ctx = ToolContext("run_1", "cnv_1", "dev_1", 99_999L)

        val listRes = tool.execute(
            ToolCall("c1", "system.read_source", buildJsonObject { put("query", "*") }),
            ctx
        )
        assertEquals(ToolStatus.SUCCESS, listRes.status)
        assertTrue(listRes.data.toString().contains("RunExecutor.kt"))

        val fileRes = tool.execute(
            ToolCall("c2", "system.read_source", buildJsonObject { put("query", "GeminiAdapter.kt") }),
            ctx
        )
        assertEquals(ToolStatus.SUCCESS, fileRes.status)
        val outStr = fileRes.data.toString()
        assertTrue(outStr.contains("1: package test"))
        assertTrue(outStr.contains("2: class GeminiAdapter"))
    }
}
