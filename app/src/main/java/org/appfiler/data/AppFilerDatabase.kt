// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Schema version 1, frozen once milestone 2 merges. Every later change is a
 * new version with a Migration and a test that existing tags survive it.
 * fallbackToDestructiveMigration is never used, in any build type.
 *
 * The exported schema is in app/schemas/ and is committed.
 */
@Database(
    entities = [TagEntity::class, AppTagEntity::class, AppTagRemovedEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(TagSourceConverter::class)
abstract class AppFilerDatabase : RoomDatabase() {
    abstract fun tagDao(): TagDao
}
