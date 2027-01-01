// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * An app carries a tag. An app is one launcher activity, so a package with two
 * launcher icons gives two apps. Package and activity are separate columns
 * because the reconciler matches on the package and remaps the activity.
 */
@Entity(
    tableName = "app_tag",
    primaryKeys = ["package_name", "activity_name", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["tag_id", "position"]),
        Index(value = ["package_name"]),
    ],
)
data class AppTagEntity(
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "activity_name") val activityName: String,
    @ColumnInfo(name = "tag_id") val tagId: Long,
    /** The order of apps within the tag. Removing an app leaves a gap; only a reorder renumbers. */
    val position: Int,
    val source: TagSource,
)
