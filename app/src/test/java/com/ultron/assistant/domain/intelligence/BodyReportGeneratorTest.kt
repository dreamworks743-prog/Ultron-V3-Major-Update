package com.ultron.assistant.domain.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyReportGeneratorTest {

    @Test
    fun `body item holds all fields`() {
        val item = BodyItem(
            id = "test_1",
            title = "Test item",
            detail = "Test detail",
            confidence = BodyConfidence.TESTED,
            isProblem = true,
            metadata = "test metadata"
        )
        assertEquals("test_1", item.id)
        assertEquals("Test item", item.title)
        assertEquals("Test detail", item.detail)
        assertEquals(BodyConfidence.TESTED, item.confidence)
        assertTrue(item.isProblem)
        assertEquals("test metadata", item.metadata)
    }

    @Test
    fun `body section holds all fields`() {
        val items = listOf(
            BodyItem("i1", "Item 1", "Detail 1", BodyConfidence.KNOWN),
            BodyItem("i2", "Item 2", "Detail 2", BodyConfidence.TESTED)
        )
        val section = BodySection(
            id = "known",
            title = "What I know",
            subtitle = "Build-time knowledge",
            items = items
        )
        assertEquals("known", section.id)
        assertEquals("What I know", section.title)
        assertEquals(2, section.items.size)
    }

    @Test
    fun `body report holds all sections and summary`() {
        val emptySection = BodySection(
            id = "test",
            title = "Test",
            subtitle = "Test subtitle",
            items = emptyList()
        )
        val report = BodyReport(
            generatedAt = 1_700_000_000_000L,
            versionName = "2.0.0",
            versionCode = 2,
            known = emptySection,
            tested = emptySection,
            assumed = emptySection,
            broken = emptySection,
            opportunities = emptySection,
            summaryLine = "Test summary line"
        )
        assertEquals(1_700_000_000_000L, report.generatedAt)
        assertEquals("2.0.0", report.versionName)
        assertEquals(2, report.versionCode)
        assertEquals("Test summary line", report.summaryLine)
    }

    @Test
    fun `body confidence has all three levels`() {
        assertEquals(3, BodyConfidence.values().size)
        assertTrue(BodyConfidence.KNOWN.label.contains("Known"))
        assertTrue(BodyConfidence.TESTED.label.contains("Tested"))
        assertTrue(BodyConfidence.ASSUMED.label.contains("Assumed"))
    }
}
