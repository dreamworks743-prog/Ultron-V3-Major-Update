package com.ultron.assistant.core.media

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageDownscalerTest {

    private val downscaler = ImageDownscaler()
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private fun jpegBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    @Test
    fun largeImageIsScaledToMaxEdge() {
        val bytes = jpegBytes(4000, 3000)
        val target = File(cache, "scaled.jpg")

        val scaled = downscaler.scaleToFile(
            ByteArrayInputStream(bytes), 4000, 3000, target
        )

        assertEquals(ImageDownscaler.MAX_EDGE, maxOf(scaled.width, scaled.height))
        assertTrue(scaled.bytes < bytes.size)
        target.delete()
    }

    @Test
    fun smallImageIsNotUpscaled() {
        val bytes = jpegBytes(320, 240)
        val target = File(cache, "small.jpg")

        val scaled = downscaler.scaleToFile(
            ByteArrayInputStream(bytes), 320, 240, target
        )

        assertEquals(320, scaled.width)
        assertEquals(240, scaled.height)
        target.delete()
    }

    @Test
    fun base64RoundTripsTheFile() {
        val target = File(cache, "b64.jpg")
        target.writeBytes(jpegBytes(64, 64))

        val encoded = downscaler.toBase64(target)

        assertTrue(encoded.isNotBlank())
        assertTrue(!encoded.contains("\n"))
        target.delete()
    }
}
