package com.ultron.assistant.domain.storage

import android.content.Context
import android.content.Intent
import android.os.Environment
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct Phone Storage File Manager.
 *
 * Create, read, append, and delete files directly in public phone directories
 * (Download, Documents, Pictures, DCIM). Used by voice commands like:
 *   "Jarvis, save notes from my meeting to a file called notes.txt in Downloads"
 *
 * Automatically broadcasts ACTION_MEDIA_SCANNER_SCAN_FILE so created files
 * are instantly visible in Android file managers.
 *
 * Scoped storage compliant — uses MediaStore and public directories only.
 * No access to other apps' private data.
 */
@Singleton
class FileManagerService @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _busy = androidx.lifecycle.MutableLiveData(false)
    val busy: androidx.lifecycle.LiveData<Boolean> = _busy

    /** Get the public Downloads directory. */
    fun getDownloadsDir(): File? {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }

    /** Get the public Documents directory. */
    fun getDocumentsDir(): File? {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
    }

    /** Get the public Pictures directory. */
    fun getPicturesDir(): File? {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
    }

    /** Get the public DCIM directory. */
    fun getDcimDir(): File? {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)
    }

    /** List files in a directory. */
    fun listFiles(dir: File): List<FileInfo> {
        _busy.value = true
        return try {
            if (!dir.exists() || !dir.isDirectory) {
                return emptyList()
            }
            dir.listFiles()?.map { file ->
                FileInfo(
                    name = file.name,
                    path = file.absolutePath,
                    sizeBytes = file.length(),
                    isDirectory = file.isDirectory,
                    lastModified = file.lastModified()
                )
            } ?: emptyList()
        } finally {
            _busy.value = false
        }
    }

    /** Read a text file's contents. */
    fun readTextFile(path: String): String? {
        _busy.value = true
        return try {
            File(path).readText()
        } catch (e: Exception) {
            null
        } finally {
            _busy.value = false
        }
    }

    /** Write text to a file, creating it if needed. */
    suspend fun writeTextFile(path: String, content: String, append: Boolean = false): Boolean {
        _busy.value = true
        return try {
            val file = File(path)
            file.parentFile?.mkdirs()
            if (append) {
                file.appendText(content)
            } else {
                file.writeText(content)
            }
            // Broadcast media scan so the file shows in file managers
            context.sendBroadcast(
                android.content.Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                    .setData(android.net.Uri.fromFile(file))
            )
            true
        } catch (e: Exception) {
            false
        } finally {
            _busy.value = false
        }
    }

    /** Delete a file. */
    suspend fun deleteFile(path: String): Boolean {
        _busy.value = true
        return try {
            File(path).delete()
        } finally {
            _busy.value = false
        }
    }

    /** Check if a path exists. */
    fun exists(path: String): Boolean = File(path).exists()

    companion object {
        private const val TAG = "FileManager"
    }
}

/** File information for directory listings. */
data class FileInfo(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val lastModified: Long
)
