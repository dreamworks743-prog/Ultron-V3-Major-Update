package com.ultron.assistant.core.media

import java.io.FilterInputStream
import java.io.InputStream

class LimitedInputStream(
    input: InputStream,
    private val maximumBytes: Long
) : FilterInputStream(input) {

    private var readCount = 0L

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) account(1)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = super.read(buffer, offset, length)
        if (count > 0) account(count)
        return count
    }

    private fun account(count: Int) {
        readCount += count
        if (readCount > maximumBytes) {
            throw AttachmentTooLargeException(maximumBytes)
        }
    }
}

class AttachmentTooLargeException(
    maximumBytes: Long
) : IllegalArgumentException(
    "The selected image exceeds the ${maximumBytes / 1024 / 1024} MB limit."
)
