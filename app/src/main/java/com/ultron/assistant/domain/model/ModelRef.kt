package com.ultron.assistant.domain.model

/**
 * Capabilities are recorded, never assumed. A value of false means either
 * "the server said no" or "we have not verified it yet"; [verified] separates
 * the two so the UI can show an honest state instead of a confident wrong one.
 */
data class ModelCapabilities(
    val textInput: Boolean = true,
    val imageInput: Boolean = false,
    val toolCalling: Boolean = false,
    val thinking: Boolean = false,
    val embedding: Boolean = false,
    val contextTokens: Int = 4096,
    val verified: Boolean = false
) {
    companion object {
        val UNKNOWN = ModelCapabilities()
    }
}

data class ModelRef(
    val id: String,
    val displayName: String,
    val family: String?,
    val parameterSize: String?,
    val quantization: String?,
    val sizeBytes: Long,
    val modifiedAt: String?,
    val capabilities: ModelCapabilities
) {
    val sizeLabel: String
        get() {
            val gb = sizeBytes / 1_000_000_000.0
            return if (gb >= 1.0) "%.1f GB".format(gb)
            else "%.0f MB".format(sizeBytes / 1_000_000.0)
        }

    val contextLabel: String
        get() {
            val k = capabilities.contextTokens / 1024
            return if (k >= 1) "${k}K" else "${capabilities.contextTokens}"
        }
}
