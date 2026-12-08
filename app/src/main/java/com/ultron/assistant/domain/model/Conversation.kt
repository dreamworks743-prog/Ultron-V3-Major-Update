package com.ultron.assistant.domain.model

data class Conversation(
    val id: String,
    val title: String,
    val modelId: String?,
    val systemPrompt: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val lastMessagePreview: String?,
    val messageCount: Int = 0,
    val pinned: Boolean = false
)
