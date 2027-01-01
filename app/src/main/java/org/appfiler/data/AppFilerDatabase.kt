// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import java.io.File

/**
 * Schema version 1, frozen once milestone 2 merges. Every later change is a
 * new version with a Migration and a test that existing tags survive it.
 * fallbackToDestructiveMigration is never used, in any build type.
 *
 * The exported schema is in app/schemas/ and is committed.
 */
@Database(
    entities = [TagEntity::class, AppTagEntity::class, AppTagRemovedEntity::class, OtherStorageEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(TagSourceConverter::class)
abstract class AppFilerDatabase : RoomDatabase() {
    abstract fun tagDao(): TagDao

    /** SQLite reported damage, whatever exception then reached AppFiler. */
    @Volatile
    private var reportedDamaged = false

    /** Kept in memory only: its tags are lost when Android stops AppFiler. */
    @Volatile
    var temporary = false
        private set

    /** It replaced a damaged one, and nothing has been read from it yet. */
    @Volatile
    private var unproven = false

    /** Called once everything has been read from it. */
    fun proven() {
        unproven = false
    }

    /**
     * Whether [failure] means that SQLite found this database damaged. A full
     * disk or a file that can't be read doesn't: the tags may be fine.
     */
    fun isDamaged(failure: Throwable): Boolean = reportedDamaged || reportsDamage(failure)

    private fun reportsDamage(failure: Throwable): Boolean =
        generateSequence(failure) { it.cause }.take(MAX_CAUSES).any { e ->
            e is SQLiteDatabaseCorruptException || e.suppressed.any { it is SQLiteDatabaseCorruptException }
        }

    companion object {
        private const val NAME = "appfiler.db"
        private const val MAX_CAUSES = 20

        @Volatile
        private var instance: AppFilerDatabase? = null

        /** Damaged, and couldn't be moved. Held here so they're never closed, not even as garbage. */
        private val leftOpen = mutableListOf<AppFilerDatabase>()

        /**
         * The one database of the process, in the app's private storage
         * (databases/appfiler.db), which the backup rules exclude.
         */
        fun get(context: Context): AppFilerDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context).also { instance = it }
            }

        internal fun file(context: Context): File = context.getDatabasePath(NAME)

        /**
         * Replaces [damaged] with an empty database, and returns it. The
         * damaged files are set aside, never deleted ([DamagedFiles]). If
         * they can't be, they stay where they are, and the new database is
         * [temporary]. So is the one after a new database that turns out
         * damaged before it was ever read, or a failing phone would fill up
         * with damaged files.
         *
         * Call it outside any transaction, and off the main thread.
         */
        fun startAgain(context: Context, damaged: AppFilerDatabase): AppFilerDatabase = synchronized(this) {
            // Another caller found the damage first: never set its new database aside.
            instance?.let { if (it !== damaged) return it }
            // Anyone still holding it gets an error once it's closed: that means the same.
            damaged.reportedDamaged = true
            val moved = !damaged.temporary && DamagedFiles(file(context)).setAside()
            // Moved first, then closed: closing can write the -wal file into
            // the database and delete it. And closed before the new one
            // opens, so nothing of the old one acts on the new files.
            // Not moved: left open, or closing would change the files it must leave alone.
            if (moved || damaged.temporary) closeQuietly(damaged) else leftOpen += damaged
            val next = if (moved && !damaged.unproven) open(context) else openTemporary(context)
            next.unproven = true
            next.also { instance = it }
        }

        /** For tests: closes the database, so the next [get] opens the file again, as a new process does. */
        internal fun closeForTest() = synchronized(this) {
            leftOpen.forEach(::closeQuietly)
            leftOpen.clear()
            instance?.close()
            instance = null
        }

        private fun closeQuietly(database: AppFilerDatabase) {
            try {
                database.close()
            } catch (e: Exception) {
                Log.w("AppFiler", "Couldn't close the damaged database", e)
            }
        }

        private fun open(context: Context): AppFilerDatabase {
            lateinit var database: AppFilerDatabase
            val factory = KeepDamagedFactory { database.reportedDamaged = true }
            database = Room.databaseBuilder(context.applicationContext, AppFilerDatabase::class.java, NAME)
                .openHelperFactory(factory)
                .build()
            return database
        }

        private fun openTemporary(context: Context): AppFilerDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppFilerDatabase::class.java)
                .build()
                .also { it.temporary = true }
    }
}
