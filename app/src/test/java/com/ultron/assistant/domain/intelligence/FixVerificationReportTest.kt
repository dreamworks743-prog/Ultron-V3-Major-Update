package com.ultron.assistant.domain.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixVerificationReportTest {

    @Test
    fun `fixed problem holds all fields`() {
        val fixed = FixedProblem(
            problemId = "p1",
            title = "Missing file",
            category = SelfTestCategory.SOURCE_CODE,
            severity = ProblemSeverity.MAJOR
        )
        assertEquals("p1", fixed.problemId)
        assertEquals("Missing file", fixed.title)
        assertEquals(SelfTestCategory.SOURCE_CODE, fixed.category)
        assertEquals(ProblemSeverity.MAJOR, fixed.severity)
    }

    @Test
    fun `still broken problem holds all fields`() {
        val broken = StillBrokenProblem(
            problemId = "p2",
            title = "Permission missing",
            category = SelfTestCategory.ENVIRONMENT,
            severity = ProblemSeverity.MODERATE,
            description = "Mic permission not granted"
        )
        assertEquals("p2", broken.problemId)
        assertEquals("Permission missing", broken.title)
        assertEquals(ProblemSeverity.MODERATE, broken.severity)
        assertEquals("Mic permission not granted", broken.description)
    }

    @Test
    fun `fix verification report all fixed`() {
        val report = FixVerificationReport(
            previousRunId = "run_1",
            currentRunId = "run_2",
            fixed = listOf(
                FixedProblem("p1", "Prob 1", SelfTestCategory.SOURCE_CODE, ProblemSeverity.MAJOR)
            ),
            stillBroken = emptyList(),
            newProblems = emptyList(),
            allFixed = true,
            verifiedAt = 1_700_000_000_000L
        )
        assertTrue(report.allFixed)
        assertEquals(1, report.fixed.size)
        assertEquals(0, report.stillBroken.size)
        assertEquals(0, report.newProblems.size)
    }

    @Test
    fun `fix verification report not all fixed`() {
        val report = FixVerificationReport(
            previousRunId = "run_1",
            currentRunId = "run_2",
            fixed = emptyList(),
            stillBroken = listOf(
                StillBrokenProblem("p1", "Prob 1", SelfTestCategory.ENVIRONMENT, ProblemSeverity.MODERATE, "desc")
            ),
            newProblems = emptyList(),
            allFixed = false,
            verifiedAt = 1_700_000_000_000L
        )
        assertFalse(report.allFixed)
        assertEquals(1, report.stillBroken.size)
    }

    @Test
    fun `test run result holds all fields`() {
        val result = TestRunResult(
            testName = "MyTest",
            evidence = SelfTestEvidence.VERIFIED,
            detail = "Test passed",
            errorMessage = null
        )
        assertEquals("MyTest", result.testName)
        assertEquals(SelfTestEvidence.VERIFIED, result.evidence)
        assertEquals("Test passed", result.detail)
        assertNull(result.errorMessage)
    }

    private fun assertNull(value: Any?) {
        assertTrue(value == null)
    }
}
