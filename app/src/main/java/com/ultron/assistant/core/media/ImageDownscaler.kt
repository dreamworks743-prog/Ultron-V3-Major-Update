package com.ultron.assistant.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downscales an image to something a local vision model can actually process.
 * Two passes: inSampleSize keeps the decode cheap, then an exact scale hits the
 * target edge. A 12 MP phone photo becomes roughly 200 KB of JPEG, which keeps
 * the request small enough for a laptop running Ollama over Wi-Fi.
 */
@Singleton
class ImageDownscaler @Inject constructor() {

    data class Scaled(val file: File, val width: Int, val height: Int, val bytes: Long)

    fun decodeBounds(stream: InputStream): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(stream, null, options)
        return options.outWidth to options.outHeight
    }

    fun scaleToFile(
        stream: InputStream,
        sourceWidth: Int,
        sourceHeight: Int,
        destination: File,
        maxEdge: Int = MAX_EDGE,
        quality: Int = QUALITY
    ): Scaled {
        val sample = sampleSizeFor(sourceWidth, sourceHeight, maxEdge)
        val decoded = BitmapFactory.decodeStream(
            stream, null, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("The image could not be decoded.")

        val scaled = exactScale(decoded, maxEdge)
        if (scaled !== decoded) decoded.recycle()

        destination.outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }

        val result = Scaled(destination, scaled.width, scaled.height, destination.length())
        scaled.recycle()
        return result
    }

    fun toBase64(file: File): String =
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)

    private fun sampleSizeFor(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= maxEdge) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun exactScale(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    companion object {
        const val MAX_EDGE = 1024
        const val QUALITY = 85
    }
}
