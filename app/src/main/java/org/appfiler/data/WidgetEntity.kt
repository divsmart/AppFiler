// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/**
 * A placed widget's settings. They're in the database, not in a preferences
 * file, because tag ids start again after a damaged database is replaced, and
 * ids kept elsewhere would then point at the wrong tags.
 */
@Entity(tableName = "widget")
data class WidgetEntity(
    /** Android's number for the placed widget. */
    @PrimaryKey @ColumnInfo(name = "widget_id") val widgetId: Int,
    /** The tag it shows now. It may name a deleted tag: then the widget's first tag shows. */
    @ColumnInfo(name = "selected_tag_id") val selectedTagId: Long? = null,
    @ColumnInfo(name = "text_size") val textSize: WidgetTextSize = WidgetTextSize.SMALL,
    @ColumnInfo(name = "show_names") val showNames: Boolean = true,
    /** The tag's name on top. Only a widget with one tag shows it: with several, they're in the column. */
    @ColumnInfo(name = "show_tag_name") val showTagName: Boolean = true,
)

/** A widget shows a tag. The order is the tags' own, so it isn't stored here. */
@Entity(
    tableName = "widget_tag",
    primaryKeys = ["widget_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = WidgetEntity::class,
            parentColumns = ["widget_id"],
            childColumns = ["widget_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["tag_id"])],
)
data class WidgetTagEntity(
    @ColumnInfo(name = "widget_id") val widgetId: Int,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

/** Stored as stable text, never as the enum's ordinal. */
enum class WidgetTextSize(val stored: String) {
    SMALL("small"),
    MEDIUM("medium"),
    LARGE("large"),
}

class WidgetTextSizeConverter {
    @TypeConverter
    fun toStored(size: WidgetTextSize): String = size.stored

    /** An unknown value is an error, not a silent default. */
    @TypeConverter
    fun fromStored(stored: String): WidgetTextSize =
        requireNotNull(WidgetTextSize.entries.firstOrNull { it.stored == stored }) { "Unknown widget text size: $stored" }
}
