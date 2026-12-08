package com.ultron.assistant.data.repository

import com.ultron.assistant.core.common.FixedClock
import com.ultron.assistant.core.database.dao.UserMemoryDao
import com.ultron.assistant.core.database.entity.UserMemoryEntity
import com.ultron.assistant.core.settings.ApiKeys
import com.ultron.assistant.core.settings.SecretStore
import com.ultron.assistant.data.provider.cloud.CloudPreconnectManager
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserMemoryAndPreconnectTest {

    private class InMemoryUserMemoryDao : UserMemoryDao {
        val rows = linkedMapOf<String, UserMemoryEntity>()
        val flow = MutableStateFlow<List<UserMemoryEntity>>(emptyList())

        override fun observeAll(): Flow<List<UserMemoryEntity>> = flow
        override suspend fun topRecent(limit: Int): List<UserMemoryEntity> =
            rows.values.sortedWith(compareByDescending<UserMemoryEntity> { it.importance }.thenByDescending { it.updatedAt }).take(limit)
        override suspend fun allForExport(): List<UserMemoryEntity> = rows.values.toList()
        override suspend fun search(query: String, scope: String, limit: Int): List<UserMemoryEntity> =
            rows.values.filter {
                it.content.contains(query, ignoreCase = true) ||
                    it.category.contains(query, ignoreCase = true) ||
                    it.factKey.contains(query, ignoreCase = true)
            }.take(limit)
        override suspend fun findByKey(factKey: String, scope: String): UserMemoryEntity? =
            rows.values.firstOrNull { it.factKey == factKey }
        override suspend fun findById(id: String): UserMemoryEntity? = rows[id]
        override suspend fun topRecentForScope(scope: String, limit: Int): List<UserMemoryEntity> =
            rows.values.take(limit)
        override suspend fun upsert(entity: UserMemoryEntity) {
            rows[entity.id] = entity
            flow.value = topRecent(50)
        }
        override suspend fun deleteById(id: String): Int = if (rows.remove(id) != null) 1 else 0
        override suspend fun deleteMatching(query: String): Int {
            val victims = rows.values.filter {
                it.factKey == query || it.content.contains(query, ignoreCase = true)
            }.map { it.id }
            victims.forEach { rows.remove(it) }
            return victims.size
        }
    }

    @Test
    fun `user memory repository deduplicates by key ranks relevant context and forgets cleanly`() = runTest {
        val clock = FixedClock(1_000L)
        val repo = UserMemoryRepositoryImpl(InMemoryUserMemoryDao(), clock, Dispatchers.Unconfined)

        val first = repo.remember("Name is Alex", category = "fact", key = "user_name", importance = 5)
        clock.fixed = 2_000L
        val updated = repo.remember("Name is Alex Mercer", category = "fact", key = "user_name", importance = 5)
        assertEquals(first.id, updated.id)

        repo.remember("Prefers espresso at 7am", category = "preference", importance = 3)
        val topForCoffee = repo.topForContext("espresso morning routine", limit = 1)
        assertEquals(1, topForCoffee.size)
        assertTrue(topForCoffee.first().content.contains("espresso"))

        assertEquals(1, repo.forgetMatching("espresso"))
        assertEquals(1, repo.listAll().size)
    }

    @Test
    fun `cloud preconnect warms active configured endpoints with cooldown rate limiting`() = runTest {
        val seenRequests = mutableListOf<Pair<HttpMethod, String>>()
        val engine = MockEngine { req ->
            seenRequests += req.method to req.url.host
            respond("", HttpStatusCode.OK)
        }
        val secrets = mockk<SecretStore> {
            every { current() } returns ApiKeys(groq = "gsk_123", ollamaCloud = "olc_456")
        }
        val clock = FixedClock(50_000L)
        val manager = CloudPreconnectManager(
            client = HttpClient(engine),
            secrets = secrets,
            clock = clock,
            appScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )

        manager.warmActiveProviders()
        assertEquals(2, seenRequests.size)
        assertTrue(seenRequests.all { it.first == HttpMethod.Head })
        assertTrue(seenRequests.any { it.second == "api.groq.com" })
        assertTrue(seenRequests.any { it.second == "ollama.com" })

        // Immediate repeat call within cooldown must not hit network again
        manager.warmActiveProviders()
        assertEquals(2, seenRequests.size)

        // After cooldown elapses, preconnect refreshes cleanly
        clock.fixed = 100_000L
        manager.warmActiveProviders()
        assertEquals(4, seenRequests.size)
    }
}
