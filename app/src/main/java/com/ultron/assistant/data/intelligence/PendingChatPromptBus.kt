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
}
