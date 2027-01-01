// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.TypeConverter

/**
 * Where a tag on an app came from. User choices always win over rules and
 * categories (docs/DESIGN.md, "User choices win").
 *
 * Stored as [dbValue], fixed text, never as the enum's name or ordinal, so
 * renaming or reordering these entries can never change stored data.
 */
enum class TagSource(val dbValue: String) {
    USER("user"),
    RULE("rule"),
    CATEGORY("category"),
    ;

    companion object {
        /** Reading back a value that isn't one of these is an error, not a silent default. */
        fun fromDbValue(value: String): TagSource =
            entries.firstOrNull { it.dbValue == value }
                ?: throw IllegalArgumentException("Unknown tag source in the database: \"$value\"")
    }
}

class TagSourceConverter {
    @TypeConverter
    fun toDbValue(source: TagSource): String = source.dbValue

    @TypeConverter
    fun fromDbValue(value: String): TagSource = TagSource.fromDbValue(value)
}
