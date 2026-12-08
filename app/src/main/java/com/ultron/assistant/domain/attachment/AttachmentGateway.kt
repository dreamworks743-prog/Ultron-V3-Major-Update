package com.ultron.assistant.domain.attachment

/**
 * What the run executor needs from attachment storage, and nothing more. The
 * implementation lives in the data layer; the domain never sees files or URIs.
 */
interface AttachmentGateway {

    /** Links freshly imported attachments to the user message they were sent with. */
    suspend fun attachToMessage(messageId: String, ids: List<String>)

    /**
     * Base64 JPEG payloads for [ids], in order. A missing file is an error, not
     * a skipped image: sending the question without the picture it refers to
     * would produce a confident answer about nothing.
     */
    suspend fun base64For(ids: List<String>): List<String>
}
