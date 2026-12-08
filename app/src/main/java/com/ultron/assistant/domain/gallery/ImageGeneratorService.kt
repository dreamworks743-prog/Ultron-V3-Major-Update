package com.ultron.assistant.domain.gallery

import android.content.Context
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class GeneratedImage(
    val file: File,
    val mediaUri: android.net.Uri?,
    val prompt: String,
    val width: Int,
    val height: Int,
    val engine: String
)

/**
 * Generates images from a text prompt using Pollinations' free endpoints.
 *
 * The endpoint list is tried in order and each failure falls through to the next:
 * flux enhanced -> flux -> flux-realism -> turbo -> default. A random seed is used per
 * request so repeated prompts do not return the same picture, and `nologo=true` keeps
 * the output clean.
 */
@Singleton
class ImageGeneratorService @Inject constructor(
    private val client: HttpClient,
    private val gallery: MediaStoreGalleryHelper,
    @ApplicationContext private val context: Context
) {
    data class Aspect(val width: Int, val height: Int)

    suspend fun generate(prompt: String, aspectRatio: String = "1:1"): Result<GeneratedImage> =
        withContext(Dispatchers.IO) {
            val aspect = aspectOf(aspectRatio)
            val seed = Random.nextInt(1, Int.MAX_VALUE)
            val encoded = URLEncoder.encode(prompt, StandardCharsets.UTF_8.toString())
            val engines = listOf("flux", "flux-realism", "turbo", "")
            var lastError: Throwable? = null

            for (engine in engines) {
                val url = buildImageUrl(encoded, aspect, seed, engine)
                val attempt = runCatching { download(url) }
                if (attempt.isFailure) {
                    lastError = attempt.exceptionOrNull()
                    UltronLog.w(TAG) { "image engine '$engine' failed: ${lastError?.message}" }
                    continue
                }
                val bytes = attempt.getOrNull()
                if (bytes == null || bytes.size < 1024) {
                    lastError = IllegalStateException("Empty image from $engine")
                    UltronLog.w(TAG) { "empty bytes from engine '$engine'" }
                    continue
                }
                val name = "ultron_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}_${seed % 1000}.jpg"
                val dir = File(context.filesDir, "generated").apply { mkdirs() }
                val file = File(dir, name).apply { writeBytes(bytes) }
                val media = gallery.saveToGallery(bytes, name)
                return@withContext Result.success(
                    GeneratedImage(
                        file = file,
                        mediaUri = media,
                        prompt = prompt,
                        width = aspect.width,
                        height = aspect.height,
                        engine = engine.ifEmpty { "pollinations" }
                    )
                )
            }
            Result.failure(lastError ?: IllegalStateException("Image generation failed"))
        }

    private fun buildImageUrl(
        encoded: String,
        aspect: Aspect,
        seed: Int,
        engine: String
    ): String {
        val sb = StringBuilder()
        sb.append("https://image.pollinations.ai/prompt/").append(encoded)
        sb.append("?width=").append(aspect.width)
        sb.append("&height=").append(aspect.height)
        sb.append("&seed=").append(seed)
        sb.append("&nologo=true")
        if (engine.isNotEmpty()) sb.append("&model=").append(engine)
        return sb.toString()
    }

    private suspend fun download(url: String): ByteArray {
        val response = client.get(url)
        if (response.status.value >= 400) error("HTTP ${response.status.value}")
        val channel = response.bodyAsChannel()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        try {
            while (total < MAX_BYTES) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
        } finally {
            channel.cancel()
        }
        if (total < 1024) error("Too small: $total bytes")
        return out.toByteArray()
    }

    fun aspectOf(ratio: String): Aspect = when (ratio.trim()) {
        "16:9" -> Aspect(1280, 720)
        "9:16" -> Aspect(720, 1280)
        "4:3" -> Aspect(1024, 768)
        "3:4" -> Aspect(768, 1024)
        else -> Aspect(1024, 1024)
    }

    companion object {
        private const val TAG = "ImageGenerator"
        private const val MAX_BYTES = 12 * 1024 * 1024
    }
}
