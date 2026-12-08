package com.ultron.assistant.data.intelligence

import android.content.Context
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.database.dao.KnowledgeDao
import com.ultron.assistant.core.database.entity.ArchKnowledgeEntity
import com.ultron.assistant.core.database.entity.TechnicalMemoryEntity
import com.ultron.assistant.core.network.UltronJson
import com.ultron.assistant.domain.intelligence.ImprovementHighlight
import com.ultron.assistant.domain.intelligence.SourceSnapshotIdentity
import com.ultron.assistant.domain.intelligence.SourceVaultEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class BundledIndexDto(
    val schemaVersion: Int = 1,
    val versionCode: Int = 1,
    val versionName: String = "",
    val snapshotHash: String = "",
    val excludedPaths: List<String> = emptyList(),
    val sourceFileCount: Int = 0,
    val unitTestFileCount: Int = 0,
    val layers: Map<String, Int> = emptyMap(),
    val permissionsDeclared: List<String> = emptyList(),
    val builtinToolIds: List<String> = emptyList(),
    val modules: List<BundledModuleDto> = emptyList(),
    val improvements: List<BundledImprovementDto> = emptyList()
)

@Serializable
private data class BundledModuleDto(
    val id: String,
    val layer: String,
    val path: String,
    val symbol: String,
    val symbols: List<String> = emptyList(),
    val deps: List<String> = emptyList(),
    val methods: List<String> = emptyList(),
    val summary: String = "",
    val sha: String = "",
    val lineCount: Int = 0,
    val excerpt: String = ""
)

@Serializable
private data class BundledImprovementDto(
    val id: String,
    val versionCode: Int,
    val title: String,
    val userBenefit: String
)

@Serializable
private data class BundledVaultDto(
    val schemaVersion: Int = 1,
    val versionCode: Int = 1,
    val versionName: String = "",
    val snapshotHash: String = "",
    val fileCount: Int = 0,
    val files: List<FullSourceFile> = emptyList()
)

@Serializable
data class FullSourceFile(
    val path: String,
    val symbol: String,
    val layer: String,
    val sha: String = "",
    val lineCount: Int = 0,
    val content: String = ""
)

data class ArchOverview(
    val versionCode: Int,
    val versionName: String,
    val indexedModules: Int,
    val layerCounts: Map<String, Int>,
    val toolIds: List<String>,
    val unitTestCount: Int
)

/**
 * Maintains Ultron's internal build-time architecture index and version-aware
 * technical memory inside Room. Source files are queried selectively on demand
 * and never stuffed wholesale into prompts or user UI.
 */
@Singleton
class ArchKnowledgeRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: KnowledgeDao,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    private val mutex = Mutex()

    @Volatile
    private var cachedBundle: BundledIndexDto? = null
    @Volatile
    private var cachedVaultRef: java.lang.ref.SoftReference<BundledVaultDto>? = null

    suspend fun ensureIndexed(): ArchOverview = withContext(io) {
        mutex.withLock {
            val bundle = loadBundle()
            val currentCount = dao.archCount()
            val indexedVersion = dao.indexedVersionCode()
            val now = clock.nowMillis()

            if (bundle != null && (currentCount == 0 || indexedVersion != bundle.versionCode)) {
                val entities = bundle.modules.map { mod ->
                    ArchKnowledgeEntity(
                        id = mod.id,
                        moduleLayer = mod.layer,
                        filePath = mod.path,
                        symbolName = mod.symbol,
                        summary = mod.summary,
                        dependenciesJson = UltronJson.encodeToString(ListSerializer(String.serializer()), mod.deps),
                        symbolsJson = UltronJson.encodeToString(ListSerializer(String.serializer()), mod.symbols),
                        contentSha = mod.sha,
                        versionCode = bundle.versionCode,
                        indexedAt = now
                    )
                }
                dao.replaceArch(entities)

                val existingImprovements = dao.memoriesByKind(KIND_IMPROVEMENT, 50).associateBy { it.id }
                val updates = bundle.improvements.map { imp ->
                    val prev = existingImprovements[imp.id]
                    TechnicalMemoryEntity(
                        id = imp.id,
                        kind = KIND_IMPROVEMENT,
                        title = imp.title,
                        userBenefit = imp.userBenefit,
                        internalEvidence = "release:${bundle.versionName} (${bundle.versionCode})",
                        status = STATUS_VERIFIED,
                        versionCode = imp.versionCode,
                        createdAt = prev?.createdAt ?: now,
                        updatedAt = now
                    )
                }
                if (updates.isNotEmpty()) dao.upsertMemories(updates)
            }

            overviewFromBundle(bundle, dao.archCount())
        }
    }

    suspend fun searchArchitecture(query: String, limit: Int = 10): List<ArchKnowledgeEntity> =
        withContext(io) {
            ensureIndexed()
            val trimmed = query.trim()
            if (trimmed.isBlank()) return@withContext dao.topArchEntries(limit)
            val direct = dao.searchArch(trimmed, limit)
            if (direct.size >= limit) return@withContext direct

            val tokens = trimmed.lowercase()
                .split(Regex("[^a-z0-9_]+"))
                .filter { it.length >= 3 && it !in STOP_WORDS }
                .distinct()
                .take(5)

            val combined = LinkedHashMap<String, ArchKnowledgeEntity>()
            direct.forEach { combined[it.id] = it }
            for (token in tokens) {
                if (combined.size >= limit) break
                dao.searchArch(token, limit).forEach { entry ->
                    if (combined.size < limit) combined.putIfAbsent(entry.id, entry)
                }
            }
            if (combined.isEmpty()) dao.topArchEntries(limit) else combined.values.take(limit)
        }

    suspend fun overview(): ArchOverview = withContext(io) {
        ensureIndexed()
    }

    suspend fun verifiedImprovements(limit: Int = 6): List<ImprovementHighlight> = withContext(io) {
        ensureIndexed()
        dao.memoriesByKind(KIND_IMPROVEMENT, limit)
            .filter { it.status == STATUS_VERIFIED }
            .map {
                ImprovementHighlight(
                    id = it.id,
                    title = it.title,
                    userBenefit = it.userBenefit,
                    recordedAt = it.updatedAt
                )
            }
    }

    suspend fun recordProposal(
        title: String,
        userBenefit: String,
        internalEvidence: String
    ): TechnicalMemoryEntity = withContext(io) {
        val now = clock.nowMillis()
        val versionCode = loadBundle()?.versionCode ?: 1
        val item = TechnicalMemoryEntity(
            id = Ids.prefixed("prop"),
            kind = KIND_PROPOSAL,
            title = title.take(120),
            userBenefit = userBenefit.take(280),
            internalEvidence = internalEvidence.take(1_200),
            status = STATUS_PLANNED,
            versionCode = versionCode,
            createdAt = now,
            updatedAt = now
        )
        dao.upsertMemories(listOf(item))
        item
    }

    suspend fun listProposals(limit: Int = 10): List<TechnicalMemoryEntity> = withContext(io) {
        dao.memoriesByKind(KIND_PROPOSAL, limit)
    }

    suspend fun snapshotIdentity(): SourceSnapshotIdentity = withContext(io) {
        val bundle = loadBundle()
        if (bundle != null) {
            SourceSnapshotIdentity(
                versionName = bundle.versionName,
                versionCode = bundle.versionCode,
                snapshotHash = bundle.snapshotHash,
                sourceFileCount = bundle.sourceFileCount,
                unitTestFileCount = bundle.unitTestFileCount,
                toolCount = bundle.builtinToolIds.size,
                excludedPaths = bundle.excludedPaths
            )
        } else {
            SourceSnapshotIdentity()
        }
    }

    suspend fun allSourcePaths(): List<String> = withContext(io) {
        loadVault()?.files?.map { it.path }
            ?: loadBundle()?.modules?.map { it.path }.orEmpty()
    }

    suspend fun readFullSource(query: String, limit: Int = 5): List<FullSourceFile> = withContext(io) {
        val vault = loadVault()
        val files = vault?.files ?: loadBundle()?.modules?.map { mod ->
            FullSourceFile(
                path = mod.path,
                symbol = mod.symbol,
                layer = mod.layer,
                sha = mod.sha,
                lineCount = mod.lineCount,
                content = mod.excerpt
            )
        }.orEmpty()
        if (files.isEmpty()) return@withContext emptyList()

        val raw = query.trim()
        if (raw.isBlank() || raw == "*") return@withContext files.take(limit)

        val lower = raw.lowercase()
        val tokens = lower.split(Regex("[^a-z0-9_.]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .distinct()

        if (tokens.isEmpty()) {
            val priority = listOf(
                "RunExecutor", "SelfKnowledgeEngine", "ChatViewModel",
                "GeminiAdapter", "CloudHttp", "ArchKnowledgeRepository"
            )
            val prioritized = priority.mapNotNull { sym ->
                files.firstOrNull { it.symbol.equals(sym, ignoreCase = true) }
            }
            return@withContext (prioritized + files).distinctBy { it.path }.take(limit)
        }

        files.mapNotNull { file ->
            val pathLower = file.path.lowercase()
            val fileName = pathLower.substringAfterLast('/')
            val symLower = file.symbol.lowercase()
            val layerLower = file.layer.lowercase()
            var score = 0
            if (fileName == lower || fileName == "$lower.kt" || pathLower.endsWith(lower)) score += 200
            if (symLower == lower) score += 180
            for (tok in tokens) {
                if (fileName == tok || fileName == "$tok.kt") score += 120
                if (symLower == tok) score += 100
                if (symLower.contains(tok)) score += 45
                if (pathLower.contains(tok)) score += 35
                if (layerLower.contains(tok)) score += 15
            }
            if (score > 0) score to file else null
        }.sortedByDescending { it.first }
            .map { it.second }
            .take(limit)
    }

    suspend fun searchVault(query: String, limit: Int = 30): List<SourceVaultEntry> = withContext(io) {
        val bundle = loadBundle() ?: return@withContext emptyList()
        val q = query.trim().lowercase()
        val filtered = if (q.isBlank()) {
            bundle.modules
        } else {
            bundle.modules.filter { m ->
                m.symbol.lowercase().contains(q) ||
                    m.path.lowercase().contains(q) ||
                    m.layer.lowercase().contains(q) ||
                    m.summary.lowercase().contains(q)
            }
        }
        filtered.take(limit).map { mod ->
            SourceVaultEntry(
                id = mod.id,
                path = mod.path,
                layer = mod.layer,
                symbol = mod.symbol,
                deps = mod.deps,
                methods = mod.methods,
                summary = mod.summary,
                sha = mod.sha,
                lineCount = mod.lineCount,
                excerpt = mod.excerpt
            )
        }
    }

    suspend fun recordVerificationRun(
        title: String,
        userBenefit: String,
        internalEvidence: String,
        status: String
    ): TechnicalMemoryEntity = withContext(io) {
        val now = clock.nowMillis()
        val bundle = loadBundle()
        val entry = TechnicalMemoryEntity(
            id = Ids.prefixed("ver"),
            kind = KIND_VERIFICATION,
            title = title.take(140),
            userBenefit = userBenefit.take(280),
            internalEvidence = internalEvidence.take(1_600),
            status = status,
            versionCode = bundle?.versionCode ?: 1,
            createdAt = now,
            updatedAt = now
        )
        dao.upsertMemories(listOf(entry))
        entry
    }

    suspend fun verificationHistory(limit: Int = 15): List<TechnicalMemoryEntity> = withContext(io) {
        dao.memoriesByKind(KIND_VERIFICATION, limit)
    }

    private fun overviewFromBundle(bundle: BundledIndexDto?, dbCount: Int): ArchOverview =
        if (bundle != null) {
            ArchOverview(
                versionCode = bundle.versionCode,
                versionName = bundle.versionName,
                indexedModules = maxOf(dbCount, bundle.sourceFileCount),
                layerCounts = bundle.layers,
                toolIds = bundle.builtinToolIds,
                unitTestCount = bundle.unitTestFileCount
            )
        } else {
            ArchOverview(
                versionCode = 1,
                versionName = "",
                indexedModules = dbCount,
                layerCounts = emptyMap(),
                toolIds = emptyList(),
                unitTestCount = 0
            )
        }

    private fun loadBundle(): BundledIndexDto? {
        cachedBundle?.let { return it }
        return runCatching {
            val raw = context.assets.open(INDEX_ASSET_PATH).bufferedReader().use { it.readText() }
            UltronJson.decodeFromString<BundledIndexDto>(raw).also { cachedBundle = it }
        }.getOrNull()
    }

    private fun loadVault(): BundledVaultDto? {
        cachedVaultRef?.get()?.let { return it }
        return runCatching {
            val raw = context.assets.open(VAULT_ASSET_PATH).bufferedReader().use { it.readText() }
            UltronJson.decodeFromString<BundledVaultDto>(raw).also {
                cachedVaultRef = java.lang.ref.SoftReference(it)
            }
        }.getOrNull()
    }

    companion object {
        const val INDEX_ASSET_PATH = "internal/ultron_knowledge_index.json"
        const val VAULT_ASSET_PATH = "internal/ultron_source_vault.json"
        const val KIND_IMPROVEMENT = "IMPROVEMENT"
        const val KIND_PROPOSAL = "PROPOSAL"
        const val KIND_VERIFICATION = "VERIFICATION"
        const val STATUS_VERIFIED = "VERIFIED"
        const val STATUS_PLANNED = "PLANNED"
        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "your", "this", "that", "how", "why",
            "what", "does", "all", "are", "from", "into", "ultron", "about"
        )
    }
}
