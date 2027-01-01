// SPDX-License-Identifier: GPL-3.0-or-later

package org.appfiler.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Sets a damaged [database] aside, next to where it was, so it's still in the
 * app's private storage and in the "database" domain the backup rules exclude.
 * "appfiler.db" becomes "appfiler-damaged-2027-01-01-101500.db", and the files
 * SQLite keeps beside it get the same name with their own ending, so SQLite's
 * tools still see them as one database.
 *
 * Nothing is ever deleted or overwritten. Plain java.io, so it has JVM tests.
 */
class DamagedFiles(
    private val database: File,
    private val now: () -> LocalDateTime = LocalDateTime::now,
    private val move: (File, File) -> Unit = { from, to -> Files.move(from.toPath(), to.toPath()) },
) {
    private val prefix = "${database.nameWithoutExtension}-damaged-"
    private val extension = ".${database.extension}"

    /**
     * Moves the database and the files beside it. Returns false if it
     * couldn't: then every file is back where it was.
     */
    fun setAside(): Boolean {
        val target = freeTarget()
        val moved = mutableListOf<Pair<File, File>>()
        return try {
            // The database last: a new one must never start beside an old
            // -wal or -journal, which SQLite would delete or apply to it.
            for (ending in BESIDE + "") {
                val from = database.with(ending)
                if (!from.exists()) continue
                val to = target.with(ending)
                move(from, to)
                moved += from to to
            }
            true
        } catch (e: IOException) {
            moved.asReversed().forEach { (from, to) -> putBack(to, from) }
            false
        }
    }

    /** The names of the damaged databases kept so far. */
    fun kept(): Set<String> = database.absoluteFile.parentFile?.list().orEmpty()
        .filterTo(HashSet()) { it.startsWith(prefix) && it.endsWith(extension) }

    private fun putBack(from: File, to: File) {
        try {
            move(from, to)
        } catch (e: IOException) {
            // It's still kept, under its new name.
        }
    }

    /** A name with the date and time that no file has yet, whatever its ending. */
    private fun freeTarget(): File {
        val stamp = prefix + STAMP.format(now())
        return generateSequence(1) { it + 1 }
            .map { n -> database.resolveSibling(stamp + (if (n == 1) "" else "-$n") + extension) }
            .first { target -> (BESIDE + "").none { target.with(it).exists() } }
    }

    private fun File.with(ending: String) = resolveSibling(name + ending)

    private companion object {
        /** What SQLite can keep beside a database. "-journal" is for phones with little memory, where Room uses no WAL. */
        val BESIDE = listOf("-wal", "-shm", "-journal")
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.ROOT)
    }
}
