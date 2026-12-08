package com.ultron.assistant.domain.intelligence

import com.ultron.assistant.core.database.entity.CapabilityRecordEntity
import com.ultron.assistant.core.database.entity.TechnicalMemoryEntity

/**
 * Generates Ultron's plain-language "How's your new body?" self-report.
 *
 * The report distinguishes three tiers of knowledge so Ultron never
 * pretends something works without evidence:
 *   - KNOWN: From Ultron's internal architecture index (build-time knowledge)
 *   - TESTED: From actual verification runs (Ultron ran checks and observed results)
 *   - ASSUMED: Ultron has not verified this; it is an assumption only
 *
 * The report is entirely conversational — no source code, no file listings,
 * no technical data exposed to the user. All internal knowledge stays in
 * Ultron's Room database.
 */
@javax.inject.Singleton
class BodyReportGenerator @javax.inject.Inject constructor(
    private val archRepo: com.ultron.assistant.data.intelligence.ArchKnowledgeRepository,
    private val knowledgeDao: com.ultron.assistant.core.database.dao.KnowledgeDao,
    private val clock: com.ultron.assistant.core.common.UltronClock
) {

    /** Generate the plain-language self-report for "How's your new body?" */
    suspend fun generateBodyReport(): BodyReport {
        val now = clock.nowMillis()
        val overview = archRepo.ensureIndexed()
        val capabilities = knowledgeDao.allCapabilities()
        val improvements = archRepo.verifiedImprovements(10)
        val verificationHistory = archRepo.verificationHistory(10)
        val proposals = archRepo.listProposals(10)

        val known = buildKnownSection(overview, capabilities)
        val tested = buildTestedSection(verificationHistory, capabilities)
        val assumed = buildAssumedSection(capabilities)
        val broken = buildBrokenSection(capabilities)
        val opportunities = buildOpportunitiesSection(improvements, proposals)

        return BodyReport(
            generatedAt = now,
            versionName = overview.versionName,
            versionCode = overview.versionCode,
            known = known,
            tested = tested,
            assumed = assumed,
            broken = broken,
            opportunities = opportunities,
            summaryLine = buildSummaryLine(known, tested, assumed, broken, opportunities)
        )
    }

    private fun buildKnownSection(
        overview: com.ultron.assistant.data.intelligence.ArchOverview,
        capabilities: List<CapabilityRecordEntity>
    ): BodySection {
        val items = mutableListOf<BodyItem>()

        items.add(BodyItem(
            id = "body_purpose",
            title = "My purpose",
            detail = "I am Ultron, an independent Android-first personal AI assistant " +
                "built by Antigravity. My job is to be trust-first, user-in-control, " +
                "and voice-native — no silent background actions, no invisible mic " +
                "or screen capture.",
            confidence = BodyConfidence.KNOWN
        ))

        items.add(BodyItem(
            id = "body_version",
            title = "My current build",
            detail = "Version ${overview.versionName} (build ${overview.versionCode}), " +
                "with ${overview.indexedModules} indexed source modules and " +
                "${overview.unitTestCount} unit test files in my internal index.",
            confidence = BodyConfidence.KNOWN
        ))

        items.add(BodyItem(
            id = "body_architecture",
            title = "My architecture",
            detail = "I am organized into layers: core (common, database, network, security, " +
                "settings, permission), domain (voice, accessibility, system, pipeline, planner, " +
                "router, tools, run, memory, mode, document, backup, translation, bubble), " +
                "data (provider, repository, diagnostics, export, proactive, termux), and " +
                "feature (chat, settings, diagnostics, intelligence, memory, activity, runs).",
            confidence = BodyConfidence.KNOWN
        ))

        items.add(BodyItem(
            id = "body_integrity",
            title = "Source integrity",
            detail = "My source code is indexed internally but never shown to you as a viewer. " +
                "I know which files exist and what they do, but I do not expose raw source code.",
            confidence = BodyConfidence.KNOWN
        ))

        return BodySection(
            id = "known",
            title = "What I know about myself",
            subtitle = "Build-time knowledge from my internal index — I have read this, not tested it.",
            items = items
        )
    }

    private fun buildTestedSection(
        verificationHistory: List<TechnicalMemoryEntity>,
        capabilities: List<CapabilityRecordEntity>
    ): BodySection {
        val items = mutableListOf<BodyItem>()

        if (verificationHistory.isEmpty()) {
            items.add(BodyItem(
                id = "tested_none",
                title = "No self-tests run yet",
                detail = "I have not run a full self-test on this build yet. " +
                    "Ask me to \"test yourself\" and I will examine my source code, " +
                    "environment, and capabilities, then report what I find.",
                confidence = BodyConfidence.TESTED
            ))
        } else {
            verificationHistory.forEach { record ->
                items.add(BodyItem(
                    id = "tested_${record.id}",
                    title = record.title,
                    detail = record.userBenefit.take(200),
                    confidence = BodyConfidence.TESTED,
                    metadata = "Status: ${record.status} · Verified build ${record.versionCode}"
                ))
            }
        }

        // Add capability truth states that are verified
        capabilities.filter { it.status == CapabilityTruthState.VERIFIED_WORKING.name }.forEach { cap ->
            items.add(BodyItem(
                id = "tested_cap_${cap.id}",
                title = "Verified: ${cap.userTitle}",
                detail = cap.userSummary.take(180),
                confidence = BodyConfidence.TESTED
            ))
        }

        return BodySection(
            id = "tested",
            title = "What I have actually tested",
            subtitle = "Evidence from real verification runs — I ran checks and observed results.",
            items = items
        )
    }

    private fun buildAssumedSection(capabilities: List<CapabilityRecordEntity>): BodySection {
        val items = mutableListOf<BodyItem>()

        capabilities.filter { it.status == CapabilityTruthState.IMPLEMENTED_BUT_UNVERIFIED.name }.forEach { cap ->
            items.add(BodyItem(
                id = "assumed_${cap.id}",
                title = "Implemented but untested: ${cap.userTitle}",
                detail = cap.userSummary.take(180) + " " +
                    "I have built this but have not run a device test to confirm it works.",
                confidence = BodyConfidence.ASSUMED
            ))
        }

        capabilities.filter { it.status == CapabilityTruthState.UNKNOWN.name }.forEach { cap ->
            items.add(BodyItem(
                id = "assumed_unk_${cap.id}",
                title = "Unknown: ${cap.userTitle}",
                detail = cap.userSummary.take(180) + " " +
                    "I do not have enough information to say whether this works.",
                confidence = BodyConfidence.ASSUMED
            ))
        }

        if (items.isEmpty()) {
            items.add(BodyItem(
                id = "assumed_none",
                title = "No assumptions",
                detail = "Every capability I know about has either been verified, " +
                    "tested, or marked as not implemented. Nothing is left as a pure assumption.",
                confidence = BodyConfidence.ASSUMED
            ))
        }

        return BodySection(
            id = "assumed",
            title = "What I am only assuming",
            subtitle = "I have not verified these — they may work or may not.",
            items = items
        )
    }

    private fun buildBrokenSection(capabilities: List<CapabilityRecordEntity>): BodySection {
        val items = mutableListOf<BodyItem>()

        capabilities.filter { it.status == CapabilityTruthState.NOT_IMPLEMENTED.name }.forEach { cap ->
            items.add(BodyItem(
                id = "broken_${cap.id}",
                title = "Not built: ${cap.userTitle}",
                detail = cap.userSummary.take(180),
                confidence = BodyConfidence.TESTED,
                isProblem = true
            ))
        }

        capabilities.filter { it.status == CapabilityTruthState.BLOCKED.name }.forEach { cap ->
            items.add(BodyItem(
                id = "broken_block_${cap.id}",
                title = "Blocked: ${cap.userTitle}",
                detail = cap.userSummary.take(180),
                confidence = BodyConfidence.TESTED,
                isProblem = true
            ))
        }

        if (items.isEmpty()) {
            items.add(BodyItem(
                id = "broken_none",
                title = "Nothing broken",
                detail = "All known capabilities are either implemented or available. " +
                    "No blocked or missing features in my current index.",
                confidence = BodyConfidence.TESTED
            ))
        }

        return BodySection(
            id = "broken",
            title = "What is broken or missing",
            subtitle = "Capabilities I know about but cannot use right now.",
            items = items
        )
    }

    private fun buildOpportunitiesSection(
        improvements: List<com.ultron.assistant.domain.intelligence.ImprovementHighlight>,
        proposals: List<TechnicalMemoryEntity>
    ): BodySection {
        val items = mutableListOf<BodyItem>()

        improvements.forEach { imp ->
            items.add(BodyItem(
                id = "opp_imp_${imp.id}",
                title = "Improvement: ${imp.title}",
                detail = imp.userBenefit.take(200),
                confidence = BodyConfidence.KNOWN
            ))
        }

        proposals.filter { it.status == "PLANNED" }.forEach { prop ->
            items.add(BodyItem(
                id = "opp_prop_${prop.id}",
                title = "Opportunity: ${prop.title}",
                detail = prop.userBenefit.take(200),
                confidence = BodyConfidence.ASSUMED,
                metadata = "Status: planned · Not yet built"
            ))
        }

        if (items.isEmpty()) {
            items.add(BodyItem(
                id = "opp_none",
                title = "No recorded opportunities",
                detail = "I have no pending improvements or opportunities in my internal memory. " +
                    "This is a good time to suggest one.",
                confidence = BodyConfidence.KNOWN
            ))
        }

        return BodySection(
            id = "opportunities",
            title = "Opportunities I see",
            subtitle = "Ways I could improve — some planned, some just ideas.",
            items = items
        )
    }

    private fun buildSummaryLine(
        known: BodySection,
        tested: BodySection,
        assumed: BodySection,
        broken: BodySection,
        opportunities: BodySection
    ): String {
        val knownCount = known.items.size
        val testedCount = tested.items.size
        val assumedCount = assumed.items.size
        val brokenCount = broken.items.count { it.isProblem }
        val oppCount = opportunities.items.size

        return "I know $knownCount things about myself, have tested $testedCount, " +
            "am assuming $assumedCount, see $brokenCount broken or missing items, " +
            "and have $oppCount improvement opportunities."
    }
}

/** A section of the body report. */
data class BodySection(
    val id: String,
    val title: String,
    val subtitle: String,
    val items: List<BodyItem>
)

/** A single item in the body report. */
data class BodyItem(
    val id: String,
    val title: String,
    val detail: String,
    val confidence: BodyConfidence,
    val isProblem: Boolean = false,
    val metadata: String? = null
)

/** Confidence level for a body report item. */
enum class BodyConfidence(val label: String) {
    KNOWN("Known — from my internal index"),
    TESTED("Tested — I ran checks and observed results"),
    ASSUMED("Assumed — I have not verified this");
}

/** The complete "How's your new body?" report. */
data class BodyReport(
    val generatedAt: Long,
    val versionName: String,
    val versionCode: Int,
    val known: BodySection,
    val tested: BodySection,
    val assumed: BodySection,
    val broken: BodySection,
    val opportunities: BodySection,
    val summaryLine: String
)
