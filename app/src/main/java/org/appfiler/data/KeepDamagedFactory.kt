// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Opens the database as Room does by default, except that a damaged one is
 * never deleted. androidx.sqlite's own onCorruption deletes the file. This one
 * only calls [onDamaged]: the files may still be in use, so they're set aside
 * later, once the operation has failed (AppFilerDatabase.startAgain).
 */
internal class KeepDamagedFactory(private val onDamaged: () -> Unit) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration(
                context = configuration.context,
                name = configuration.name,
                callback = KeepDamaged(configuration.callback),
                useNoBackupDirectory = configuration.useNoBackupDirectory,
                // True would delete the file when it can't be opened, for any reason.
                allowDataLossOnRecovery = false,
            ),
        )

    private inner class KeepDamaged(private val room: SupportSQLiteOpenHelper.Callback) :
        SupportSQLiteOpenHelper.Callback(room.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)

        override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            room.onUpgrade(db, oldVersion, newVersion)

        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
            room.onDowngrade(db, oldVersion, newVersion)

        override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)

        /** Never calls Room's or super's: both delete the file. */
        override fun onCorruption(db: SupportSQLiteDatabase) {
            Log.e("AppFiler", "SQLite reports the database as damaged")
            onDamaged()
        }
    }
}
