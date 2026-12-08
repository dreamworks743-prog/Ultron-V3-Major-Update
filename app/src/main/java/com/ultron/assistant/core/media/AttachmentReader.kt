package com.ultron.assistant.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads a SAF content URI safely. Size and MIME type are checked from the
 * content resolver BEFORE any bytes are read, so a 2 GB file is rejected
 * without being streamed into memory.
 */
@Singleton
class AttachmentReader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    data class Probe(val displayName: String, val sizeBytes: Long, val mimeType: String)

    fun probe(uri: Uri): UltronResult<Probe> {
        val mime = context.contentResolver.getType(uri)
            ?: return UltronResult.Err(UltronError.Validation("Ultron could not identify that file type."))

        if (mime !in ALLOWED_MIME) {
            return UltronResult.Err(
                UltronError.Validation("Only JPEG, PNG and WebP images can be attached. That file is $mime.")
            )
        }

        var name = "image"
        var size = -1L

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }

        if (size > MAX_BYTES) {
            return UltronResult.Err(
                UltronError.Validation(
                    "That image is ${size / 1_000_000} MB. The limit is ${MAX_BYTES / 1_000_000} MB."
                )
            )
        }

        return UltronResult.Ok(Probe(name, size, mime))
    }

    fun openStream(uri: Uri) = context.contentResolver.openInputStream(uri)

    companion object {
        const val MAX_BYTES = 25L * 1024 * 1024
        val ALLOWED_MIME = setOf("image/jpeg", "image/png", "image/webp")
    }
}
