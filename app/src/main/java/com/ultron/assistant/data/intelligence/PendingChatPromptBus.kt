package com.ultron.assistant.data.intelligence

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight coordinator allowing Super Intelligence findings to open the existing
 * main chat with a focused investigation prompt—never creating a second chat UI.
 */
@Singleton
class PendingChatPromptBus @Inject constructor() {
    private val _pendingPrompt = MutableStateFlow<String?>(null)
    val pendingPrompt: StateFlow<String?> = _pendingPrompt.asStateFlow()

    fun enqueue(prompt: String) {
        _pendingPrompt.value = prompt.trim()
    }

    fun consume(): String? {
        val current = _pendingPrompt.value
        _pendingPrompt.value = null
        return current
    }

    private val _pendingDraft = MutableStateFlow<String?>(null)

    /** Text placed in the composer without being sent, e.g. shared or selected text. */
    val pendingDraft: StateFlow<String?> = _pendingDraft.asStateFlow()

    fun enqueueDraft(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) _pendingDraft.value = clean
    }

    fun consumeDraft(): String? {
        val current = _pendingDraft.value
        _pendingDraft.value = null
        return current
    }

    private val _pendingAttachments = MutableStateFlow<List<android.net.Uri>>(emptyList())

    /** Images (including PDF pages rendered to PNG) shared into Ultron. */
    val pendingAttachments: StateFlow<List<android.net.Uri>> = _pendingAttachments.asStateFlow()

    fun enqueueAttachments(uris: List<android.net.Uri>) {
        if (uris.isNotEmpty()) _pendingAttachments.value = _pendingAttachments.value + uris
    }

    fun consumeAttachments(): List<android.net.Uri> {
        val current = _pendingAttachments.value
        _pendingAttachments.value = emptyList()
        return current
    }
}
