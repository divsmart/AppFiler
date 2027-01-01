// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A tag. [name] is shown as the user typed it, after normalising
 * (org.appfiler.tags.TagName). [nameKey] makes names unique ignoring case,
 * including outside ASCII, which SQLite's NOCASE can't do.
 *
 * The id is AUTOINCREMENT, so it's never reused: undoing a tag delete can put
 * the tag back under its old id without colliding with a newer tag.
 */
@Entity(
    tableName = "tag",
    indices = [Index(value = ["name_key"], unique = true)],
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "name_key") val nameKey: String,
    /** The order of tags. */
    val position: Int,
)
