package com.ultron.assistant.feature.chat

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.ultron.assistant.domain.model.Attachment
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Decodes a stored attachment at thumbnail resolution. No image library is used
 * in v0.1: these are local files already capped at 1024px, so a sampled decode
 * is enough and adds no dependency.
 */
@Composable
fun AttachmentThumbnail(
    attachment: Attachment,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, attachment.storedPath) {
        value = withContext(Dispatchers.IO) {
            val file = File(attachment.storedPath)
            if (!file.exists()) return@withContext null
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
        }
    }

    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = attachment.displayName,
            modifier = modifier,
            contentScale = contentScale
        )
    }
}
