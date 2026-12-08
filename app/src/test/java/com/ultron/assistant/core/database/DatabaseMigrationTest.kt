package com.ultron.assistant.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseMigrationTest {

    @Test
    fun `migration 1 to 2 creates all internal knowledge tables and indexes`() {
        val statements = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(capture(statements)) } returns Unit

        assertEquals(1, UltronDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, UltronDatabase.MIGRATION_1_2.endVersion)

        UltronDatabase.MIGRATION_1_2.migrate(db)

        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `arch_knowledge`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_arch_knowledge_module_layer`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_arch_knowledge_symbol_name`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `capability_registry`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `technical_memory`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_technical_memory_kind`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_technical_memory_status`"))
    }

    @Test
    fun `migration 2 to 3 creates user memory table and indexes`() {
        val statements = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(capture(statements)) } returns Unit

        assertEquals(2, UltronDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, UltronDatabase.MIGRATION_2_3.endVersion)

        UltronDatabase.MIGRATION_2_3.migrate(db)

        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `user_memory`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_user_memory_category`"))
        assertTrue(joined.contains("CREATE INDEX IF NOT EXISTS `index_user_memory_fact_key`"))
    }

    @Test
    fun `migration 3 to 4 adds provenance columns and blueprint tables`() {
        val statements = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(capture(statements)) } returns Unit

        assertEquals(3, UltronDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, UltronDatabase.MIGRATION_3_4.endVersion)

        UltronDatabase.MIGRATION_3_4.migrate(db)

        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("ALTER TABLE `user_memory` ADD COLUMN `provenance`"))
        assertTrue(joined.contains("ALTER TABLE `user_memory` ADD COLUMN `confidence`"))
        assertTrue(joined.contains("ALTER TABLE `user_memory` ADD COLUMN `scope`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `audit_events`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `task_plans`"))
        assertTrue(joined.contains("CREATE TABLE IF NOT EXISTS `proactive_insights`"))
    }
}
