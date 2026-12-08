package com.ultron.assistant.domain.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfTestResultTest {

    @Test
    fun `self test check holds all fields`() {
        val check = SelfTestCheck(
            id = "check_1",
            title = "Test check",
            category = SelfTestCategory.SOURCE_CODE,
            evidence = SelfTestEvidence.VERIFIED,
            detail = "Check passed",
            canRetry = true,
            fixPrompt = null
        )
        assertEquals("check_1", check.id)
        assertEquals("Test check", check.title)
        assertEquals(SelfTestCategory.SOURCE_CODE, check.category)
        assertEquals(SelfTestEvidence.VERIFIED, check.evidence)
        assertEquals("Check passed", check.detail)
        assertTrue(check.canRetry)
        assertNull(check.fixPrompt)
    }

    @Test
    fun `self test evidence has all four levels`() {
        assertEquals(4, SelfTestEvidence.values().size)
        assertTrue(SelfTestEvidence.VERIFIED.label.contains("Verified"))
        assertTrue(SelfTestEvidence.FAILED.label.contains("Failed"))
        assertTrue(SelfTestEvidence.SKIPPED.label.contains("Skipped"))
        assertTrue(SelfTestEvidence.ASSUMED.label.contains("Assumed"))
    }

    @Test
    fun `self test category has all categories`() {
        assertEquals(7, SelfTestCategory.values().size)
        assertEquals(SelfTestCategory.SOURCE_CODE, SelfTestCategory.valueOf("SOURCE_CODE"))
        assertEquals(SelfTestCategory.ENVIRONMENT, SelfTestCategory.valueOf("ENVIRONMENT"))
        assertEquals(SelfTestCategory.UNIT_TESTS, SelfTestCategory.valueOf("UNIT_TESTS"))
        assertEquals(SelfTestCategory.CAPABILITIES, SelfTestCategory.valueOf("CAPABILITIES"))
        assertEquals(SelfTestCategory.CONNECTIONS, SelfTestCategory.valueOf("CONNECTIONS"))
        assertEquals(SelfTestCategory.STORAGE, SelfTestCategory.valueOf("STORAGE"))
        assertEquals(SelfTestCategory.VOICE, SelfTestCategory.valueOf("VOICE"))
    }

    @Test
    fun `self test problem holds all fields`() {
        val problem = SelfTestProblem(
            id = "prob_1",
            title = "Test problem",
            category = SelfTestCategory.ENVIRONMENT,
            severity = ProblemSeverity.MAJOR,
            description = "Test description",
            evidence = SelfTestEvidence.FAILED,
            affectedFiles = listOf("file1.kt", "file2.kt"),
            suggestedFix = "Fix the issue",
            autoFixable = true
        )
        assertEquals("prob_1", problem.id)
        assertEquals("Test problem", problem.title)
        assertEquals(ProblemSeverity.MAJOR, problem.severity)
        assertEquals(SelfTestEvidence.FAILED, problem.evidence)
        assertEquals(2, problem.affectedFiles.size)
        assertEquals("Fix the issue", problem.suggestedFix)
        assertTrue(problem.autoFixable)
    }

    @Test
    fun `problem severity has all levels`() {
        assertEquals(4, ProblemSeverity.values().size)
        assertEquals(ProblemSeverity.MINOR, ProblemSeverity.valueOf("MINOR"))
        assertEquals(ProblemSeverity.MODERATE, ProblemSeverity.valueOf("MODERATE"))
        assertEquals(ProblemSeverity.MAJOR, ProblemSeverity.valueOf("MAJOR"))
        assertEquals(ProblemSeverity.CRITICAL, ProblemSeverity.valueOf("CRITICAL"))
    }

    @Test
    fun `device snapshot holds all fields`() {
        val device = DeviceSnapshot(
            sdkInt = 35,
            hasAndroidSdk = false,
            hasGradle = false,
            hasAdb = false,
            micPermission = true,
            notificationPermission = false,
            accessibilityServiceEnabled = false,
            storageAvailable = true,
            memoryAvailableMb = 1024,
            notes = listOf("note1", "note2")
        )
        assertEquals(35, device.sdkInt)
        assertFalse(device.hasAndroidSdk)
        assertTrue(device.micPermission)
        assertFalse(device.notificationPermission)
        assertEquals(2, device.notes.size)
    }

    @Test
    fun `self test result holds all fields`() {
        val checks = listOf(
            SelfTestCheck("c1", "Check 1", SelfTestCategory.SOURCE_CODE, SelfTestEvidence.VERIFIED, "ok")
        )
        val problems = listOf(
            SelfTestProblem("p1", "Problem 1", SelfTestCategory.ENVIRONMENT, ProblemSeverity.MINOR, "desc", SelfTestEvidence.FAILED, emptyList(), null, false)
        )
        val device = DeviceSnapshot(35, false, false, false, true, false, false, true, 512, emptyList())
        val result = SelfTestResult(
            runId = "run_1",
            startedAt = 1_700_000_000_000L,
            completedAt = 1_700_000_001_000L,
            overallStatus = SelfTestOverallStatus.SOME_FAIL,
            checks = checks,
            problems = problems,
            antigravityPrompt = "Fix prompt",
            deviceInfo = device
        )
        assertEquals("run_1", result.runId)
        assertEquals(1_700_000_000_000L, result.startedAt)
        assertEquals(SelfTestOverallStatus.SOME_FAIL, result.overallStatus)
        assertEquals(1, result.checks.size)
        assertEquals(1, result.problems.size)
        assertEquals("Fix prompt", result.antigravityPrompt)
        assertNotNull(result.deviceInfo)
    }

    @Test
    fun `self test overall status has all levels`() {
        assertEquals(5, SelfTestOverallStatus.values().size)
        assertEquals(SelfTestOverallStatus.ALL_PASS, SelfTestOverallStatus.valueOf("ALL_PASS"))
        assertEquals(SelfTestOverallStatus.SOME_FAIL, SelfTestOverallStatus.valueOf("SOME_FAIL"))
        assertEquals(SelfTestOverallStatus.CRITICAL_FAIL, SelfTestOverallStatus.valueOf("CRITICAL_FAIL"))
        assertEquals(SelfTestOverallStatus.PARTIAL_SKIP, SelfTestOverallStatus.valueOf("PARTIAL_SKIP"))
        assertEquals(SelfTestOverallStatus.NO_TESTS_RUN, SelfTestOverallStatus.valueOf("NO_TESTS_RUN"))
    }

    @Test
    fun `verification record holds all fields`() {
        val record = VerificationRecord(
            id = "ver_1",
            versionCode = 2,
            versionName = "2.0.0",
            runId = "run_1",
            overallStatus = SelfTestOverallStatus.ALL_PASS,
            passedChecks = 10,
            failedChecks = 0,
            skippedChecks = 0,
            assumedChecks = 0,
            problemCount = 0,
            verifiedAt = 1_700_000_000_000L,
            notes = "All good"
        )
        assertEquals("ver_1", record.id)
        assertEquals(2, record.versionCode)
        assertEquals(10, record.passedChecks)
        assertEquals(0, record.failedChecks)
        assertEquals("All good", record.notes)
    }

    private fun assertNull(value: Any?) {
        assertTrue(value == null)
    }
}
