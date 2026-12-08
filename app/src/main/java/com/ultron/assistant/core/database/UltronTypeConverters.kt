package com.ultron.assistant.core.database

import androidx.room.TypeConverter

/**
 * Only primitives and strings cross the Room boundary. Enums are stored as
 * their name so a renamed constant breaks loudly at read time rather than
 * silently shifting ordinals, which is the classic ordinal-storage bug.
 */
class UltronTypeConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String? = value?.joinToString("\u001F")

    @TypeConverter
    fun toStringList(value: String?): List<String>? =
        value?.split("\u001F")?.filter { it.isNotEmpty() }
}
