package com.ultron.assistant.data.provider.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudRankingTest {

    private fun gm(name: String, method: String = "generateContent") =
        CloudRanking.GeminiModel("models/$name", listOf(method))

    @Test
    fun geminiPrefersStableFlashAndKeepsAliasLast() {
        val r = CloudRanking.rankGemini(
            listOf(
                gm("gemini-2.5-pro"), gm("gemini-2.5-flash"), gm("gemini-2.5-flash-lite"),
                gm("gemini-3-flash-preview"), gm("gemini-2.5-flash-image"), gm("gemini-2.0-flash-exp"),
                gm("text-embedding-004", "embedContent")
            )
        )
        assertEquals("gemini-2.5-flash", r.first())
        assertEquals("gemini-flash-latest", r.last())
        assertFalse(r.any { it.contains("image") || it.contains("exp") || it.contains("embedding") })
        assertTrue(r.indexOf("gemini-2.5-flash-lite") < r.indexOf("gemini-2.5-pro"))
        assertTrue(r.indexOf("gemini-2.5-pro") < r.indexOf("gemini-3-flash-preview"))
    }

    @Test
    fun geminiOnlyListsWhatTheKeyCanUse() {
        assertEquals(
            listOf("gemini-2.0-flash-001", "gemini-flash-latest"),
            CloudRanking.rankGemini(listOf(gm("gemini-2.0-flash-001")))
        )
    }

    @Test
    fun nvidiaOrderAndFilter() {
        val r = CloudRanking.rankNvidia(
            listOf(
                "nvidia/nv-embedqa-e5-v5", "meta/llama-3.1-8b-instruct", "meta/llama-3.3-70b-instruct",
                "meta/llama-3.2-11b-vision-instruct", "foo/bar-chat"
            )
        )
        assertEquals("meta/llama-3.3-70b-instruct", r[0])
        assertEquals("meta/llama-3.1-8b-instruct", r[1])
        assertTrue("foo/bar-chat" in r)
        assertFalse(r.any { it.contains("embed") || it.contains("vision") })
    }

    @Test
    fun ollamaTierByHardware() {
        assertEquals("qwen2.5:1.5b", CloudRanking.pickOllama(3.6, 1.5, 20.0)?.tag)
        assertEquals("qwen2.5:3b", CloudRanking.pickOllama(7.3, 3.0, 30.0)?.tag)
        assertEquals("qwen2.5:7b", CloudRanking.pickOllama(11.3, 6.0, 30.0)?.tag)
        assertEquals("qwen2.5:3b", CloudRanking.pickOllama(11.3, 6.0, 3.0)?.tag)
        assertEquals("qwen2.5:0.5b", CloudRanking.pickOllama(1.8, 0.8, 5.0)?.tag)
        assertNull(CloudRanking.pickOllama(8.0, 4.0, 1.0))
    }

    @Test
    fun bestInstalledPrefersLargestKnown() {
        assertEquals("qwen2.5:3b", CloudRanking.bestInstalled(listOf("qwen2.5:0.5b", "qwen2.5:3b")))
        assertEquals("custom:1b", CloudRanking.bestInstalled(listOf("custom:1b")))
        assertNull(CloudRanking.bestInstalled(emptyList()))
    }

    @Test
    fun groqOrderAndFilter() {
        val ranked = CloudRanking.rankGroq(
            listOf("whisper-large-v3", "llama-3.1-8b-instant", "llama-3.3-70b-versatile", "custom-chat")
        )
        assertEquals("llama-3.3-70b-versatile", ranked[0])
        assertEquals("llama-3.1-8b-instant", ranked[1])
        assertFalse(ranked.any { it.contains("whisper") })
    }
}
