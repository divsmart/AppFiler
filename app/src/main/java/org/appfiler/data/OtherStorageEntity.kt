// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * An app with stored data that was last seen on storage that can be taken
 * out, such as an SD card. Android gives the same answer for an app on an
 * ejected card as for an uninstalled one, so while a package is in this
 * table, its tags are never deleted for being NotFound
 * (docs/plans/milestone-2.md, §2).
 *
 * It's a table of its own, not a column on app_tag: an undo puts old app_tag
 * rows back, and must not put back where the app was.
 */
@Entity(tableName = "app_on_other_storage")
data class OtherStorageEntity(@PrimaryKey @ColumnInfo(name = "package_name") val packageName: String)
