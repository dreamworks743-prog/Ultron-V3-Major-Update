package com.ultron.assistant.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FtsQueryBuilderTest {

    @Test
    fun `words become a prefix AND query`() {
        assertEquals(
            "\"dentist\"* AND \"appointment\"*",
            FtsQueryBuilder.build("dentist appointment")
        )
    }

    @Test
    fun `fts operators are treated as ordinary terms`() {
        assertEquals(
            "\"secret\"* AND \"or\"* AND \"token\"*",
            FtsQueryBuilder.build("secret OR token")
        )
    }

    @Test
    fun `punctuation-only query is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            FtsQueryBuilder.build("!!!")
        }
    }

    @Test
    fun `query is bounded`() {
        val result = FtsQueryBuilder.build(
            "one two three four five six seven eight nine ten"
        )
        assertEquals(8, result.split(" AND ").size)
    }
}
