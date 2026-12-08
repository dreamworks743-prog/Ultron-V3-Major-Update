package com.ultron.assistant.domain.document

import android.content.Context
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bounded local document Q&A (RAG-lite).
 *
 * Ultron indexes the user's documents locally — page by page, with citations
 * per page. No vector database is used before memory scope is proven (per
 * Ultron's constraint). Instead, this does keyword-based retrieval over
 * extracted text, then asks the model to answer using only the retrieved
 * pages, citing page numbers.
 *
 * All processing is local. The document text never leaves the phone unless
 * the user explicitly picks a cloud model for the answer step.
 */
@Singleton
class DocumentQaEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _indexing = androidx.lifecycle.MutableLiveData(false)
    val indexing: androidx.lifecycle.LiveData<Boolean> = _indexing

    private val _indexedDocs = androidx.lifecycle.MutableLiveData<List<IndexedDocument>>(emptyList())
    val indexedDocs: androidx.lifecycle.LiveData<List<IndexedDocument>> = _indexedDocs

    /** Index a document file (PDF, TXT, MD). Returns the document id. */
    suspend fun indexDocument(path: String, fileName: String): IndexResult {
        val text = extractText(path) ?: return IndexResult.Failed("Could not extract text from $fileName")
        val pages = splitIntoPages(text)
        val doc = IndexedDocument(
            id = "doc_${System.currentTimeMillis()}",
            fileName = fileName,
            path = path,
            pages = pages,
            indexedAt = System.currentTimeMillis()
        )
        _indexedDocs.value = _indexedDocs.value.orEmpty() + doc
        _indexing.value = false
        UltronLog.i(TAG) { "Indexed $fileName: ${pages.size} page(s), ${text.length} char(s)" }
        return IndexResult.Success(doc.id, pages.size)
    }

    /** Ask a question about the indexed documents. Returns answer + page citations. */
    suspend fun ask(question: String, model: (context: String) -> String): QaAnswer {
        val docs = _indexedDocs.value.orEmpty()
        if (docs.isEmpty()) {
            return QaAnswer(answer = "No documents indexed yet. Add a PDF or text file first.", citations = emptyList())
        }

        // Keyword-based retrieval: find pages containing question keywords.
        val keywords = question.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }
        val relevantPages = docs.flatMap { doc ->
            doc.pages.filter { page ->
                keywords.any { keyword -> page.text.lowercase().contains(keyword) }
            }.map { page ->
                CitedPage(docId = doc.id, fileName = doc.fileName, pageNumber = page.pageNumber, text = page.text)
            }
        }.distinctBy { it.pageNumber }

        // Bound context: top 8 pages to keep context window safe.
        val bounded = relevantPages.take(8)
        if (bounded.isEmpty()) {
            return QaAnswer(
                answer = "No relevant pages found in the indexed documents.",
                citations = emptyList()
            )
        }

        val contextText = bounded.joinToString("\n---\n") { page ->
            "[${page.fileName} p.${page.pageNumber}] ${page.text.take(1500)}"
        }

        val answer = model(contextText + "\n\nQuestion: $question\nAnswer using only the cited pages above, and cite page numbers like [File p.N].")

        val citations = bounded.distinctBy { it.fileName }.map { page ->
            Citation(fileName = page.fileName, pageNumber = page.pageNumber)
        }

        return QaAnswer(answer = answer, citations = citations)
    }

    /** Remove an indexed document. */
    fun removeDocument(docId: String) {
        _indexedDocs.value = _indexedDocs.value.orEmpty().filter { it.id != docId }
    }

    private fun extractText(path: String): String? {
        // PDF extraction would use PdfRenderer (Android API 21+) or a local
        // PDF library. TXT/MD are read directly. For now, read as text.
        return java.io.File(path).readText().takeIf { it.isNotEmpty() }
    }

    private fun splitIntoPages(text: String): List<Page> {
        // Split on form feed or double newlines as page boundaries.
        val rawPages = text.split("\u000C").filter { it.isNotBlank() }
        return rawPages.mapIndexed { index, t ->
            Page(pageNumber = index + 1, text = t.trim())
        }
    }

    companion object {
        private const val TAG = "DocumentQaEngine"
    }
}

/** A document that has been indexed locally. */
data class IndexedDocument(
    val id: String,
    val fileName: String,
    val path: String,
    val pages: List<Page>,
    val indexedAt: Long
)

/** A single page of an indexed document. */
data class Page(
    val pageNumber: Int,
    val text: String
)

/** A page cited in an answer, with enough context for the model. */
data class CitedPage(
    val docId: String,
    val fileName: String,
    val pageNumber: Int,
    val text: String
)

/** A citation shown to the user. */
data class Citation(
    val fileName: String,
    val pageNumber: Int
)

/** The answer to a document Q&A question, with page citations. */
data class QaAnswer(
    val answer: String,
    val citations: List<Citation>
)

sealed class IndexResult {
    data class Success(val documentId: String, val pageCount: Int) : IndexResult()
    data class Failed(val reason: String) : IndexResult()
}
