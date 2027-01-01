// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * The user removed this tag from this app by hand, so rules and categories
 * never put it back (docs/DESIGN.md, "User choices win").
 *
 * A pair (app, tag) is never in both this table and app_tag:
 * TagRepository keeps that invariant on every write.
 */
@Entity(
    tableName = "app_tag_removed",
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
        Index(value = ["tag_id"]),
        Index(value = ["package_name"]),
    ],
)
data class AppTagRemovedEntity(
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "activity_name") val activityName: String,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)
