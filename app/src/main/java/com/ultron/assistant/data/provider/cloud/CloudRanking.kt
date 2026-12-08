package com.ultron.assistant.data.provider.cloud

/**
 * Chooses which cloud and local models to try, from what the account or device
 * can actually use. Nothing here hard-codes a single model id: a model that
 * Google or NVIDIA retires must degrade to the next candidate, not break chat.
 */
object CloudRanking {

    /* ---------------- Gemini ---------------- */

    data class GeminiModel(val name: String, val methods: List<String>)

    private data class Candidate(val id: String, val stable: Int, val family: Int, val version: Double)

    private val geminiPattern = Regex("""^gemini-(\d+(?:\.\d+)?)-(flash-lite|flash|pro)(?:-(.+))?$""")
    private val geminiSkip = listOf(
        "image", "tts", "audio", "live", "embedding", "robotics",
        "computer", "thinking", "exp", "vision"
    )
    private val threeDigits = Regex("""\d{3}""")

    /**
     * Stable releases first, then flash over flash-lite over pro (speed and
     * free-tier quota), then newer versions. The "-latest" alias is always the
     * last resort.
     */
    fun rankGemini(models: List<GeminiModel>): List<String> {
        val ranked = models
            .filter { "generateContent" in it.methods }
            .map { it.name.removePrefix("models/") }
            .mapNotNull { id ->
                val match = geminiPattern.matchEntire(id) ?: return@mapNotNull null
                val suffix = match.groupValues[3]
                if (geminiSkip.any { suffix.contains(it) }) return@mapNotNull null
                val family = when (match.groupValues[2]) {
                    "flash" -> 3
                    "flash-lite" -> 2
                    else -> 1
                }
                val stable = if (suffix.isEmpty() || suffix.matches(threeDigits)) 1 else 0
                Candidate(id, stable, family, match.groupValues[1].toDouble())
            }
            .sortedWith(
                compareByDescending<Candidate> { it.stable }
                    .thenByDescending { it.family }
                    .thenByDescending { it.version }
            )
            .map { it.id }
        return (ranked + GEMINI_LATEST).distinct()
    }

    const val GEMINI_LATEST = "gemini-flash-latest"

    /* ---------------- NVIDIA NIM (OpenAI compatible) ---------------- */

    private val nvidiaPreferred = listOf(
        "nvidia/nemotron-3.5-lightning-30b-a3b",
        "nvidia/nemotron-3.5-bolt-e4b",
        "minimaxai/minimax-m3.1-flash",
        "z-ai/glm-5.3-flash",
        "google/gemma-3-12b-it",
        "mistralai/mistral-large-4-1t-a52b",
        "nvidia/nemotron-3-ultra-550b-a55b",
        "thinkingmachines/inkling-2-small",
        "moonshotai/kimi-k3.1-pro",
        "meta/llama-3.3-70b-instruct",
        "meta/llama-3.1-70b-instruct",
        "nvidia/llama-3.1-nemotron-70b-instruct",
        "mistralai/mixtral-8x22b-instruct-v0.1",
        "meta/llama-3.1-8b-instruct",
        "meta/llama3-8b-instruct"
    )
    private val nvidiaSkip = Regex(
        "vision|embed|guard|reward|safety|parse|retriev|clip|vlm|rerank|-vl|nemoguard|translate|" +
            "pii|detector|calibration|decider|starcoder|cosmos-reason"
    )

    fun rankNvidia(ids: List<String>): List<String> {
        val preferred = nvidiaPreferred.filter { it in ids }
        val rest = ids.filter {
            it !in preferred &&
                !nvidiaSkip.containsMatchIn(it.lowercase())
        }
        return (preferred + rest).distinct()
    }

    /* ---------------- Groq ---------------- */

    private val groqPreferred = listOf(
        "llama-3.3-70b-versatile",
        "openai/gpt-oss-120b",
        "qwen/qwen3.8-27b",
        "llama-3.1-8b-instant",
        "qwen/qwen3-32b",
        "mixtral-8x7b-32768"
    )
    private val groqSkip = Regex("whisper|guard|tts|playai|orpheus")

    fun rankGroq(ids: List<String>): List<String> {
        val preferred = groqPreferred.filter { it in ids }
        val rest = ids.filter { it !in preferred && !groqSkip.containsMatchIn(it) }
        return (preferred + rest).distinct()
    }

    /* ---------------- Cerebras ---------------- */

    private val cerebrasPreferred = listOf(
        "qwen-3.8-27b",
        "llama-3.3-70b",
        "llama3.1-8b",
        "qwen-3-32b",
        "gpt-oss-120b"
    )
    private val cerebrasSkip = Regex("embed|guard|whisper|tts|rerank")

    fun rankCerebras(ids: List<String>): List<String> {
        val clean = ids.filter { !cerebrasSkip.containsMatchIn(it.lowercase()) }
        val preferred = cerebrasPreferred.filter { it in clean }
        val rest = clean.filter { it !in preferred }
        return (preferred + rest).distinct()
    }

    /* ---------------- Ollama Cloud ---------------- */

    private val ollamaCloudSkip = Regex("embed|rerank|clip|whisper|tts|clef")
    private val ollamaCloudPreferred = listOf(
        "gemini-3-flash-preview",
        "glm-5.3-flash",
        "deepseek-v4.1-flash",
        "mimo-v2.6-flash",
        "minimax-m3.1-flash",
        "gemma4:31b",
        "gpt-oss:20b",
        "gpt-oss:120b"
    )

    fun rankOllamaCloud(ids: List<String>): List<String> {
        val chat = ids.filter { !ollamaCloudSkip.containsMatchIn(it.lowercase()) }
        val preferred = ollamaCloudPreferred.filter { it in chat }
        val smallOrFast = chat.filter {
            it !in preferred && (
                it.contains("flash", ignoreCase = true) ||
                    it.contains("3b", ignoreCase = true) ||
                    it.contains("8b", ignoreCase = true) ||
                    it.contains("14b", ignoreCase = true) ||
                    it.contains("20b", ignoreCase = true) ||
                    it.contains("31b", ignoreCase = true) ||
                    it.contains("32b", ignoreCase = true) ||
                    it.contains("70b", ignoreCase = true)
                )
        }
        return (preferred + smallOrFast + chat).distinct()
    }

    /* ---------------- OpenRouter (Free Only Backup) ---------------- */

    const val OPENROUTER_FREE_ROUTER = "openrouter/free"

    fun rankOpenRouterFree(models: List<CloudParsers.OpenRouterModelMeta>): List<String> {
        val freeModels = models
            .filter { it.isFree }
            .map { it.id }
            .filterNot { it.contains("embed", ignoreCase = true) }
        return (listOf(OPENROUTER_FREE_ROUTER) + freeModels).distinct()
    }

    /* ---------------- Ollama on this phone ---------------- */

    data class Tier(val tag: String, val sizeGb: Double, val minTotalGb: Double, val minAvailGb: Double)

    val ollamaLadder = listOf(
        Tier("qwen2.5:0.5b", 0.4, 0.0, 0.5),
        Tier("qwen2.5:1.5b", 1.0, 3.0, 1.0),
        Tier("qwen2.5:3b", 1.9, 5.0, 1.8),
        Tier("qwen2.5:7b", 4.7, 10.5, 4.5)
    )

    /** The largest tier that fits total RAM, free RAM and free storage with 1 GB spare. */
    fun pickOllama(totalGb: Double, availGb: Double, freeDiskGb: Double): Tier? =
        ollamaLadder.lastOrNull {
            totalGb >= it.minTotalGb && availGb >= it.minAvailGb && freeDiskGb >= it.sizeGb + 1.0
        }

    /** Prefers the biggest ladder model that is installed, else any installed chat model. */
    fun bestInstalled(installed: List<String>): String? =
        ollamaLadder.reversed().firstOrNull { it.tag in installed }?.tag
            ?: installed.firstOrNull { !it.contains("embed", ignoreCase = true) }
            ?: installed.firstOrNull()
}
