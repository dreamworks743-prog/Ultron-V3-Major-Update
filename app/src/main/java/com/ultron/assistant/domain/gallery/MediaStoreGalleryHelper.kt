package com.ultron.assistant.domain.gallery

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class GalleryImage(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val dateAdded: Long,
    val size: Long
)

/**
 * Direct port of PocketStrike's `MainActivity.kt` MediaStore helpers. Images
 * are written into `Pictures/Ultron`, marked pending while the bytes are being
 * copied so a half-written file never appears in the gallery, then published.
 * On pre-Q devices the file is written to the public Pictures directory and
 * handed to the media scanner.
 */
@Singleton
class MediaStoreGalleryHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun saveToGallery(bytes: ByteArray, displayName: String, mimeType: String = "image/jpeg"): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveScoped(bytes, displayName, mimeType)
            } else {
                saveLegacy(bytes, displayName)
            }
        }.onFailure {
            UltronLog.w(TAG) { "saveToGallery failed: ${it.message}" }
        }.getOrNull()
    }

    private fun saveScoped(bytes: ByteArray, displayName: String, mimeType: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_PICTURES}/Ultron")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Cannot open output stream")
        val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, publish, null, null)
        return uri
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(bytes: ByteArray, displayName: String): Uri {
        val dir = File(
            android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_PICTURES
            ),
            "Ultron"
        ).apply { mkdirs() }
        val file = File(dir, displayName)
        file.writeBytes(bytes)
        android.media.MediaScannerConnection.scanFile(
            context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null
        )
        return Uri.fromFile(file)
    }

    fun queryGallery(): List<GalleryImage> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        } else null
        val args = if (selection != null) arrayOf("%Pictures/Ultron%") else null

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val out = mutableListOf<GalleryImage>()
        runCatching {
            context.contentResolver.query(
                collection, projection, selection, args,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    out.add(
                        GalleryImage(
                            id = id,
                            uri = Uri.withAppendedPath(collection, id.toString()),
                            displayName = cursor.getString(nameCol) ?: "image_$id.jpg",
                            dateAdded = cursor.getLong(dateCol),
                            size = cursor.getLong(sizeCol)
                        )
                    )
                }
            }
        }.onFailure { UltronLog.w(TAG) { "queryGallery failed: ${it.message}" } }
        return out
    }

    fun delete(uri: Uri): Boolean = runCatching {
        context.contentResolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    /** Shares a generated image through FileProvider when possible. */
    fun share(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share image"))
    }

    fun fileProviderUri(file: File): Uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrDefault(Uri.fromFile(file))

    companion object {
        const val TAG = "MediaStoreGallery"
    }
}
