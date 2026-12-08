package com.ultron.assistant.domain.document

import com.ultron.assistant.domain.translation.TranslationSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentQaEngineTest {

    @Test
    fun `page data class holds page number and text`() {
        val page = Page(pageNumber = 3, text = "Hello world")
        assertEquals(3, page.pageNumber)
        assertEquals("Hello world", page.text)
    }

    @Test
    fun `indexed document holds id filename path pages and timestamp`() {
        val pages = listOf(Page(1, "page one"), Page(2, "page two"))
        val doc = IndexedDocument(
            id = "doc_1",
            fileName = "manual.pdf",
            path = "/files/manual.pdf",
            pages = pages,
            indexedAt = 1_700_000_000_000L
        )
        assertEquals("doc_1", doc.id)
        assertEquals("manual.pdf", doc.fileName)
        assertEquals(2, doc.pages.size)
        assertEquals(1_700_000_000_000L, doc.indexedAt)
    }

    @Test
    fun `cited page holds doc id file name page number and text`() {
        val cited = CitedPage(
            docId = "doc_1",
            fileName = "manual.pdf",
            pageNumber = 2,
            text = "installation steps"
        )
        assertEquals("doc_1", cited.docId)
        assertEquals("manual.pdf", cited.fileName)
        assertEquals(2, cited.pageNumber)
        assertEquals("installation steps", cited.text)
    }

    @Test
    fun `citation holds file name and page number`() {
        val citation = Citation(fileName = "manual.pdf", pageNumber = 2)
        assertEquals("manual.pdf", citation.fileName)
        assertEquals(2, citation.pageNumber)
    }

    @Test
    fun `qa answer holds answer and citations`() {
        val citations = listOf(Citation("manual.pdf", 2), Citation("guide.pdf", 5))
        val answer = QaAnswer(answer = "See page 2 and page 5.", citations = citations)
        assertEquals("See page 2 and page 5.", answer.answer)
        assertEquals(2, answer.citations.size)
    }

    @Test
    fun `index result success holds document id and page count`() {
        val result: IndexResult = IndexResult.Success("doc_1", 10)
        assertTrue(result is IndexResult.Success)
        val success = result as IndexResult.Success
        assertEquals("doc_1", success.documentId)
        assertEquals(10, success.pageCount)
    }

    @Test
    fun `index result failed holds reason`() {
        val result: IndexResult = IndexResult.Failed("corrupt file")
        assertTrue(result is IndexResult.Failed)
        assertEquals("corrupt file", (result as IndexResult.Failed).reason)
    }

    @Test
    fun `translation source enum has offline and cloud`() {
        assertEquals(2, TranslationSource.values().size)
        assertTrue(TranslationSource.valueOf("Offline") == TranslationSource.Offline)
        assertTrue(TranslationSource.valueOf("Cloud") == TranslationSource.Cloud)
    }

    @Test
    fun `language holds tag name and offlineAvailable`() {
        val lang = Language(tag = "en-US", name = "English", offlineAvailable = true)
        assertEquals("en-US", lang.tag)
        assertEquals("English", lang.name)
        assertTrue(lang.offlineAvailable)
    }
}
