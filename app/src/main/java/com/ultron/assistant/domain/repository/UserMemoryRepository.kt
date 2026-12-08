package com.ultron.assistant.domain.repository

import kotlinx.coroutines.flow.Flow

data class UserMemory(
    val id: String,
    val category: String,
    val key: String,
    val content: String,
    val importance: Int = 3,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val provenance: String = "user",
    val confidence: Int = 100,
    val scope: String = "global"
)

object MemoryCategory {
    const val PREFERENCE = "preference"
    const val FACT = "fact"
    const val PROJECT = "project"
    const val EPISODIC = "episodic"
    const val LEARNED_RULE = "learned_rule"
    const val CONVERSATION = "conversation"

    val ORDERED_STORAGE_CATEGORIES = listOf(
        LEARNED_RULE,
        PREFERENCE,
        FACT,
        PROJECT,
        EPISODIC
    )
}

/**
 * Persistent personal memory layer for Ultron (preferences, personal facts,
 * project context, episodic outcomes, and learned rules) persisted in local SQLite.
 */
interface UserMemoryRepository {
    fun observeAll(): Flow<List<UserMemory>>
    suspend fun listAll(limit: Int = 50): List<UserMemory>
    suspend fun search(query: String, scope: String = "global", limit: Int = 15): List<UserMemory>
    suspend fun topForContext(query: String?, scope: String = "global", limit: Int = 8): List<UserMemory>
    suspend fun learnedRules(limit: Int = 8): List<UserMemory>
    suspend fun remember(
        content: String,
        category: String = MemoryCategory.FACT,
        key: String? = null,
        importance: Int = 3,
        provenance: String = "user",
        confidence: Int = 100,
        scope: String = "global"
    ): UserMemory
    suspend fun getById(id: String): UserMemory?
    suspend fun forgetById(id: String): Boolean
    suspend fun forgetMatching(query: String): Int
}
