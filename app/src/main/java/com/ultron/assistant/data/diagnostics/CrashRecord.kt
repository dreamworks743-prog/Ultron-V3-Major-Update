package com.ultron.assistant.data.diagnostics

import kotlinx.serialization.Serializable

@Serializable
data class CrashRecord(
    val id: String,
    val occurredAt: Long,
    val appVersion: String,
    val androidVersion: Int,
    val device: String,
    val exceptionType: String,
    val message: String?,
    val stackTrace: String
)
