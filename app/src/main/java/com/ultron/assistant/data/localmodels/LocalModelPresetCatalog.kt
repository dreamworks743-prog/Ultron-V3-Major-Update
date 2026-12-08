package com.ultron.assistant.data.localmodels

/**
 * The curated catalogue from the V3 blueprint. Every entry is a Q4_K_M GGUF,
 * which is the quantisation that keeps a small model usable on a phone without
 * exhausting RAM. Sizes are the download sizes; [ramMb] is the rough resident
 * footprint once the weights and the KV cache are in memory.
 */
data class LocalModelPreset(
    val id: String,
    val name: String,
    val file: String,
    val url: String,
    val sizeMb: Int,
    val ramMb: Int,
    val note: String
)

object LocalModelPresetCatalog {

    val presets: List<LocalModelPreset> = listOf(
        LocalModelPreset(
            id = "smollm2_135m",
            name = "SmolLM2 135M",
            file = "SmolLM2-135M-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf",
            sizeMb = 106,
            ramMb = 320,
            note = "Tiny and fast; good for drafting and simple replies."
        ),
        LocalModelPreset(
            id = "smollm2_360m",
            name = "SmolLM2 360M",
            file = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
            sizeMb = 271,
            ramMb = 640,
            note = "Better coherence, still light enough for older phones."
        ),
        LocalModelPreset(
            id = "qwen2_5_0_5b",
            name = "Qwen2.5 0.5B",
            file = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            sizeMb = 398,
            ramMb = 900,
            note = "Strong multilingual small model."
        ),
        LocalModelPreset(
            id = "llama3_2_1b",
            name = "Llama 3.2 1B",
            file = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            sizeMb = 808,
            ramMb = 1600,
            note = "Best general-purpose balance at 1B parameters."
        ),
        LocalModelPreset(
            id = "deepseek_r1_1_5b",
            name = "DeepSeek R1 Distill 1.5B",
            file = "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            sizeMb = 1120,
            ramMb = 2100,
            note = "Reasoning-oriented; needs 4 GB+ of free RAM."
        ),
        LocalModelPreset(
            id = "llama3_2_3b",
            name = "Llama 3.2 3B",
            file = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sizeMb = 2020,
            ramMb = 3600,
            note = "The largest preset; only for 8 GB devices."
        )
    )

    fun byId(id: String): LocalModelPreset? = presets.firstOrNull { it.id == id }
    fun byFile(file: String): LocalModelPreset? = presets.firstOrNull { it.file == file }
}
