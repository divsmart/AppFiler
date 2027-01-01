// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * Version 1 is milestone 2's, and frozen. Version 2 adds the widgets, and version 3
 * their "Show tag name". Every
 * later change is a new version with a Migration and a test that existing tags
 * survive it. A migration may run from the widget, before anyone opens AppFiler.
 * fallbackToDestructiveMigration is never used, in any build type.
 *
 * The exported schema is in app/schemas/ and is committed.
 */
@Database(
    entities = [
        TagEntity::class,
        AppTagEntity::class,
        AppTagRemovedEntity::class,
        OtherStorageEntity::class,
        WidgetEntity::class,
        WidgetTagEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(TagSourceConverter::class, WidgetTextSizeConverter::class)
abstract class AppFilerDatabase : RoomDatabase() {
    abstract fun tagDao(): TagDao

    abstract fun widgetDao(): WidgetDao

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

    /** SQLite has found this database damaged. MainViewModel then sets it aside, even if what it reads itself is fine. */
    val foundDamaged: Boolean get() = reportedDamaged

    /**
     * For the widgets, which find damage but never deal with it. Notes damage
     * that [block] meets, and once it's known, never touches the file again:
     * it's kept as it is until AppFiler is opened and sets it aside.
     */
    fun <T> unlessDamaged(block: () -> T): T {
        if (reportedDamaged) throw SQLiteDatabaseCorruptException("Already found damaged")
        try {
            return block()
        } catch (e: Exception) {
            if (isDamaged(e)) reportedDamaged = true
            throw e
        }
    }

    private fun reportsDamage(failure: Throwable): Boolean =
        generateSequence(failure) { it.cause }.take(MAX_CAUSES).any { e ->
            e is SQLiteDatabaseCorruptException || e.suppressed.any { it is SQLiteDatabaseCorruptException }
        }

    companion object {
        private const val NAME = "appfiler.db"
        private const val MAX_CAUSES = 20

        /**
         * Adds "Show tag name". A widget placed before it looks the same
         * afterwards, so there it's off. Its text was always drawn small,
         * whatever was stored, since no setting changed it yet.
         */
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `widget` ADD COLUMN `show_tag_name` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `widget` SET `text_size` = 'small'")
            }
        }

        /** Adds the widget tables, and touches nothing else. The SQL is Room's own, from app/schemas/…/2.json. */
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `widget` (`widget_id` INTEGER NOT NULL, `selected_tag_id` INTEGER, " +
                        "`text_size` TEXT NOT NULL, `show_names` INTEGER NOT NULL, PRIMARY KEY(`widget_id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `widget_tag` (`widget_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`widget_id`, `tag_id`), " +
                        "FOREIGN KEY(`widget_id`) REFERENCES `widget`(`widget_id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                        "FOREIGN KEY(`tag_id`) REFERENCES `tag`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_widget_tag_tag_id` ON `widget_tag` (`tag_id`)")
            }
        }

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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
            return database
        }

        private fun openTemporary(context: Context): AppFilerDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppFilerDatabase::class.java)
                .build()
                .also { it.temporary = true }
    }
}
