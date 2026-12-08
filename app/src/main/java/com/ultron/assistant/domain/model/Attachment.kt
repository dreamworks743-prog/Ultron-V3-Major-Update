package com.ultron.assistant.domain.model

/**
 * An image the user attached to a message. [storedPath] is a file inside the
 * app's private storage: the original content URI is not kept, because its
 * permission grant does not survive a process restart.
 */
data class Attachment(
    val id: String,
    val messageId: String?,
    val conversationId: String,
    val kind: AttachmentKind,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val storedPath: String,
    val createdAt: Long
)

enum class AttachmentKind { IMAGE }
