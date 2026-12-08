package com.ultron.assistant.domain.search

object FtsQueryBuilder {

    /**
     * Converts user text into a conservative AND query. FTS operators supplied
     * by the model or user are treated as text rather than executable syntax.
     */
    fun build(raw: String): String {
        val terms = TERM.findAll(raw.lowercase())
            .map { it.value }
            .filter { it.length >= 2 }
            .take(MAX_TERMS)
            .toList()

        require(terms.isNotEmpty()) {
            "Search must contain at least one word with two characters."
        }

        return terms.joinToString(" AND ") { "\"${it.replace("\"", "\"\"")}\"*" }
    }

    private val TERM = Regex("[\\p{L}\\p{N}_-]+")
    private const val MAX_TERMS = 8
}
