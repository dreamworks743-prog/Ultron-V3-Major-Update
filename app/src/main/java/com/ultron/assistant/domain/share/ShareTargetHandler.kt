package com.ultron.assistant.domain.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Share → Ultron entry point.
 *
 * Handles plain text, a single image, many images, and PDFs. A PDF is rendered
 * to PNG pages with the platform [PdfRenderer] so a vision model can actually
 * read it; there is no bundled PDF text engine and no pretend extraction.
 * Shared items stay out of task history by design.
 */
@Singleton
class ShareTargetHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher
) {

    data class SharedInput(
        val text: String? = null,
        val images: List<Uri> = emptyList(),
        val pdfName: String? = null
    ) {
        val isEmpty: Boolean get() = text.isNullOrBlank() && images.isEmpty()
    }

    /** Returns what Ultron could actually take from the intent, or null. */
    suspend fun read(intent: Intent): SharedInput? {
        val action = intent.action ?: return null
        return when (action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (selected.isNullOrBlank()) null else SharedInput(text = selected)
            }
            Intent.ACTION_SEND -> single(intent)
            Intent.ACTION_SEND_MULTIPLE -> multiple(intent)
            else -> null
        }
    }

    private suspend fun single(intent: Intent): SharedInput? {
        val type = intent.type.orEmpty()
        if (type.startsWith("text/")) {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            val combined = listOfNotNull(subject, text).joinToString("\n").trim()
            return if (combined.isBlank()) null else SharedInput(text = combined)
        }
        val uri = streamUri(intent) ?: return null
        return when {
            type.startsWith("image/") -> SharedInput(images = listOf(uri))
            type == "application/pdf" -> {
                val rendered = renderPdf(uri)
                val pages = rendered.getOrNull()
                if (pages == null) {
                    UltronLog.w(TAG, rendered.exceptionOrNull() ?: IllegalStateException("pdf")) {
                        "could not render shared PDF"
                    }
                    null
                } else {
                    SharedInput(images = pages, pdfName = displayName(uri))
                }
            }
            else -> null
        }
    }

    private suspend fun multiple(intent: Intent): SharedInput? {
        @Suppress("DEPRECATION")
        val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        if (uris.isEmpty()) return null
        val images = mutableListOf<Uri>()
        var pdfName: String? = null
        for (uri in uris) {
            val resolved = context.contentResolver.getType(uri).orEmpty()
            when {
                resolved.startsWith("image/") -> images += uri
                resolved == "application/pdf" -> {
                    val pages = renderPdf(uri).getOrNull()
                    if (pages != null) {
                        images += pages
                        if (pdfName == null) pdfName = displayName(uri)
                    }
                }
            }
        }
        return if (images.isEmpty()) null else SharedInput(images = images, pdfName = pdfName)
    }

    private fun streamUri(intent: Intent): Uri? {
        @Suppress("DEPRECATION")
        val direct = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        return direct ?: intent.data
    }

    private suspend fun renderPdf(uri: Uri): Result<List<Uri>> = withContext(io) {
        runCatching {
            val descriptor: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("The PDF could not be opened.")
            descriptor.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount.coerceIn(1, MAX_PDF_PAGES)
                    val outDir = File(context.cacheDir, "shared_pdf").apply { mkdirs() }
                    outDir.listFiles()?.forEach { it.delete() }
                    val uris = mutableListOf<Uri>()
                    for (index in 0 until count) {
                        renderer.openPage(index).use { page ->
                            val width = (page.width * PDF_SCALE).toInt().coerceAtLeast(1)
                            val height = (page.height * PDF_SCALE).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val file = File(outDir, "page_${index + 1}.png")
                            FileOutputStream(file).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                            }
                            bitmap.recycle()
                            uris += Uri.fromFile(file)
                        }
                    }
                    uris
                }
            }
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull() ?: (uri.lastPathSegment ?: "document.pdf")

    private companion object {
        const val TAG = "ShareTargetHandler"
        const val MAX_PDF_PAGES = 3
        const val PDF_SCALE = 2.0f
    }
}
