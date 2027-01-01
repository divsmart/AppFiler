// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import android.content.Context
import androidx.core.content.edit

/**
 * Whether the person still has to be told that a damaged database was set
 * aside. That's read from the kept files themselves, so it can't be missed if
 * AppFiler is stopped just after moving them. Only the names of the files the
 * person has been told about are stored, in a private SharedPreferences file,
 * which the data-extraction rules exclude. Not for the main thread.
 */
class DamageNotice(context: Context) {
    private val files = DamagedFiles(AppFilerDatabase.file(context))
    private val prefs = context.getSharedPreferences("damaged", Context.MODE_PRIVATE)

    fun isDue(): Boolean = (files.kept() - prefs.getStringSet(TOLD, null).orEmpty()).isNotEmpty()

    /** The person closed the message. */
    fun close() = prefs.edit { putStringSet(TOLD, files.kept()) }

    private companion object {
        const val TOLD = "told"
    }
}
